# Leave -> Service Book integration (ALMS Gate C)

Service Book (`employee_service_book`) is an **employment-history record**. It is not a leave balance, an accrual, a payroll calculation or a policy resolver: the Leave engine stays authoritative for every leave transaction, Payroll for every rupee. The Service Book records the qualifying event that a leave transaction produced - once, with a stable link back to its source.

Nothing here adds a second Service Book, a second Leave ledger or a second opening-balance mechanism. The existing table, its V109 source-trace columns and its unique index `uq_service_book_leave_source` are reused.

## 1. Architecture

| Concern | Mechanism |
|---|---|
| Storage / history | `employee_service_book` - append-only in practice: an event is never edited or deleted; a correction is a **new compensating entry** with its own source type |
| Source linkage | `leave_source_type` / `leave_source_id` (+ `leave_ledger_entry_id`, `leave_financial_event_id`, `leave_revision_id`); business reference in `order_number` (`LV-<application>`, `ELE-<encashment>`, `TSE-<settlement>`) |
| Exactly once | DB: partial unique index `(leave_source_type, leave_source_id, COALESCE(leave_revision_id,0))`. Service: `LeaveServiceBookPostingService` locks the leave-application row first (`findForUpdate`), then checks, then inserts - concurrent deliveries serialise and the loser sees the winner's entry (without the lock the index still prevents a duplicate, but the loser fails with a constraint error) |
| Which leave categories post | The **rule the application was sanctioned under**: `leave_category_rules.service_book_event`, read from the application's `policy_snapshot` (so a later rule version - Gate B - never changes an earlier application). Read-only in the governance catalogue (`WORKFLOW_FLAGS`) |
| Single trigger path | `LeaveApplicationService.postServiceBookIfRequired(...)` - called at final sanction (`doSanction`), at conversion (`convertSanctioned`, both the reversal of the original and the new leave) and at cancellation of a sanctioned leave (`cancel`). Never at draft / submit / reject / pending-cancel. Encashment and terminal settlement post from `LeaveEncashmentService` / `TerminalLeaveVerificationService` (sanction) and reverse from `reverseApproved` (both through `LeaveServiceBookPostingService.postEncashmentReversal`) |
| Atomicity | Every trigger runs inside the same transaction as the leave / financial decision: if the entry cannot be written the sanction rolls back - there is no "sanctioned but not recorded" state |
| Narrative | Human-readable text lives in `remarks` (the e-Service Book page shows `remarks` in preference to `event_description`): category name, dates, days, `LV-` / `ELE-` / `TSE-` reference, actor employee code, conversion / reversal reason. No internal database ids |
| Timeline | `GET /api/service-book/{id}/timeline` (ESS + HR) and `GET /api/v1/employees/{id}/service-book` (HR directory) - ordered by event date then id, carrying the source trace |
| Authorization | Own Service Book (SELF) **or** the DB-backed `SERVICE_BOOK_VIEW` permission in a scope that covers the employee (ALL_JCI / OFFICE / HO; REGION fails closed). Granted (V124) to `HR_ADMIN`, `HR_ADMIN_PERS`, `HR_MAKER_PERS`; **not** to `SYSTEM_ADMIN` / `SUPER_ADMIN` / `USER`. No JWT role name grants anything by itself |

## 2. Event matrix

| Event | Class | Authoritative source | Trigger | Service Book event type | Correction |
|---|---|---|---|---|---|
| EOL | REQUIRED | `leave_applications` | final sanction | `EOL_LWP` | `EOL_LWP_CANCELLED` (cancel / conversion) |
| Leave Not Due | REQUIRED | `leave_applications` | final sanction | `LEAVE_NOT_DUE` | `LEAVE_NOT_DUE_CANCELLED` (recovery stays PAYROLL_INTEGRATION_PENDING) |
| Educational / Study | REQUIRED | `leave_applications` | final sanction | `EDUCATIONAL_LEAVE` | `EDUCATIONAL_LEAVE_CANCELLED` |
| Sabbatical | REQUIRED | `leave_applications` | final sanction | `SABBATICAL_LEAVE` | `SABBATICAL_LEAVE_CANCELLED` |
| EL encashment (in-service) | REQUIRED | `leave_encashment_applications` | Finance (Gate 2) approval | `EARNED_LEAVE_ENCASHABLE` | `EARNED_LEAVE_ENCASHABLE_REVERSED` (source `IN_SERVICE_EL_ENCASHMENT_REVERSAL`) - added in Gate C |
| EL encashment arrear | REQUIRED (financial only) | `leave_financial_revisions` | disbursement | `EARNED_LEAVE_ENCASHABLE` (revision-linked) | n/a (no leave debit) |
| Terminal EL/HPL settlement | REQUIRED | `terminal_settlements` | settlement approval | `EARNED_LEAVE_ENCASHABLE` (`TSE-`) | `EARNED_LEAVE_ENCASHABLE_REVERSED` (source `TERMINAL_LEAVE_ENCASHMENT_REVERSAL`) - added in Gate C |
| EL, HPL, Commuted (HPL x2) | NOT_REQUIRED | Leave ledger / leave account | - | - | ledger reversal is the correction record |
| CL, RH | NOT_REQUIRED | Leave Record Card (Annexure 1) | - | - | - |
| Maternity, Paternity, Adoption, Miscarriage, Child Care | NOT_REQUIRED | `leave_applications` (non-debit) | - | - | - |
| SCL, Compensatory, contractual / outsourced / casual categories, Medical | NOT_REQUIRED | `leave_applications` | - | - | - |
| Cancellation | follows the original | | cancel of a **sanctioned** leave | `<TYPE>_CANCELLED` | idempotent; pending / draft withdrawal posts nothing |
| Conversion | follows the categories involved | | `convertSanctioned` | reversal of a flagged original + entry for a flagged target | narrative names the conversion |
| Curtailment / extension / recall | NOT_APPLICABLE | not implemented as leave events (an extension is a new application) | | | |
| Migration / baseline take-on | NOT_REQUIRED | Leave ledger `MIGRATION_OPENING_BALANCE` (Gate A) | | | the physical Service Book is the *evidence* of an opening balance, not a target of it |
| Late-attendance deductions, LWP from shortage | NOT_REQUIRED | Attendance / Payroll | | | not leave events |

The four flagged categories are exactly the rule set of the accepted Supplementary Leave Policy (`SUPPLEMENTARY_LEAVE_POLICY_COMPLIANCE.md`, section 1 "Service Book"). No JCI business rule was added.

## 3. Changes made in Gate C

* `LeaveServiceBookPostingService`: row lock (real concurrency), readable narrative + business reference, conversion / cancellation reason, `postEncashmentReversal`.
* `LeaveApplicationService`: one trigger helper replaces four copy-pasted conditions; the balance-bearing cancel / reversal branches now post too (latent asymmetry - no current category is both flagged and balance-bearing).
* `LeaveEncashmentService.reverseApproved` and `TerminalSettlementService.reverseApproved`: compensating Service Book entry (previously the original stayed in history with no trace of its reversal).
* V124 + `ServiceBookController` / `EmployeeController` read paths: `SERVICE_BOOK_VIEW` replaces the legacy JWT-claim `hasRole('HR_ADMIN')` on both timeline endpoints (a scope bypass otherwise: one path scoped, one not). The manual career-event POST is unchanged.
* Frontend (`serviceBookEvent.ts`, `ServiceBookPage.tsx`): the Leave source trace no longer labels every non-terminal entry "In-service EL encashment ELE-n"; titles / tone for the new correction entries.

## 4. Not in scope / deferred

`LEAVE_BASELINE_DUAL_SSOT` (Leave Baseline vs Gate A) - DEFERRED_TO_INTEGRATED_UAT. LND payroll recovery, HALF_PAY money, suspension-as-dies-non, REGION semantics (fails closed), genuine HR historical reconciliation, Employee 2801 - unchanged. The legacy pre-V109 DA-arrear clearance entry (`LeaveEncashmentService.recordArrearClearance`, written by payroll finalisation, no source link) is a Payroll-owned path and was left as is.

## 5. Tests

`LeaveServiceBookGateCIT` (13), `ServiceBookGateCSecurityIT` (2, real RBAC + scope over HTTP), `ServiceBookControllerTest` (6), `LeaveEncashmentUnifiedPoolTest` (+1), `TerminalLeaveP4IT` (reversal assertions), `CommutedLeaveHplConcurrencyAndLedgerIT` (classification), `CleanDatabaseBootstrapIT` (V123 -> V124), `serviceBookEvent.test.ts` (+4).
