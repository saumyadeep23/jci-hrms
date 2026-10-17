# Arrear Management & Financial Impact Framework — Specification

**Document Status:** DRAFT — FUTURE IMPLEMENTATION SPECIFICATION
**Implementation Status:** NOT IMPLEMENTED
**Baseline:** Repository architecture inspected directly from source (not from a prior report) as of this specification exercise, against migration baseline B117, V1–V125 (V125 = EL Encashment 50% ceiling + pre-sanction withdrawal, current accepted baseline).

Throughout this document: **CURRENT STATE** describes what the code does today, verified by reading it; **TARGET STATE** describes the proposed future design; **GAP** names what's missing between them; **OPEN DECISION** flags something this document deliberately does not resolve. No proposed feature is described as operational.

---

## 1. Document Control

| | |
|---|---|
| Repository | `E:\jci-hrms-dev-env` |
| Scope of this exercise | Read-only architecture discovery + specification authoring |
| Files changed by this exercise | Exactly one: this file |
| Verification method | Every architectural claim below was checked by reading the actual current source (service/controller/entity/migration/test files), not merely by trusting the prior implementation task's report — see §4 for the reconciliation |

## 2. Status

DRAFT. Not reviewed. Not approved. No implementation has started or is authorized by this document.

## 3. Purpose

To determine, from source evidence, what a future **JCI-wide Arrear Management & Financial Impact Framework** can reuse from the existing `LeaveFinancialRevisionService` architecture, what needs extension, what needs a new orchestration layer, and what is genuinely missing — before any code is written.

## 4. Scope

In scope: EL Encashment as the first affected transaction type; the six confirmed future revision types (DA Enhancement, Pay Revision, Retrospective Promotion, Retrospective Pay Fixation, Retrospective Increment, Basic Pay Correction); bulk-exercise and individual-impact initiation modes; candidate/tranche processing; RBAC target mapping; payment routing; Service Book boundary; audit trail.

## 5. Non-Goals

Not in scope: implementing anything; the Pay Revision Simulator; resolving REGION scope; resolving negative-differential handling; migrating `LeaveEncashmentController`/`LeaveFinancialRevisionController` off legacy roles; SALARY or any transaction type beyond EL Encashment; PIMS/upstream-event design (promotion, pay fixation, increment workflows themselves).

---

## 6. Existing Architecture Discovery — Method

Every class named in the brief was opened and read directly in this session: `LeaveFinancialRevisionService.java` (243 lines), `LeaveFinancialRevisionController.java` (65), `LeaveFinancialRevision.java` (66), `LeaveFinancialEvent.java` (31), `LeaveFinancialRevisionStatus.java`/`LeaveFinancialEventStatus.java` (enums), `LeaveRevisionSource.java` (interface), `InServiceEncashmentRevisionSource.java`, `TerminalEncashmentRevisionSource.java`, `SupplementaryDisbursementService.java` (122), `LeaveServiceBookPostingService.java` (130), `RbacSecurity.java` (147), migration `V109__leave_financial_revisions_and_encashment_snapshot.sql` (full DDL including every CHECK constraint), `LeaveFinancialRevisionServiceTest.java` (all 19 test methods), `LeaveFinancialProcessingPage.tsx` (304 lines), and the relevant `frontend/src/types/api.ts` response types. RBAC seed data was grepped directly from `B117__authoritative_baseline.sql` and `V94__rbac_core_schema.sql`/`V97`.

## 7. Current-State Architecture

```mermaid
flowchart TD
    subgraph "CURRENT: In-service EL Encashment"
        A[Employee applies] --> B["LeaveEncashmentService.apply()<br/>15-day min, 50% cap, annual-once, withdrawal"]
        B --> C["hrApprove() - hasRole('HR_ADMIN')"]
        C --> D["financeApprove() - hasRole('FINANCE_ADMIN')<br/>debits EL, writes Service Book sanction entry"]
        D --> E{"isPayrollActive(employee)?"}
        E -->|yes| F[Payroll consumes LeaveFinancialEvent]
        E -->|no| G[SupplementaryDisbursementService.createFor]
    end
    subgraph "CURRENT: Financial Revision (arrear)"
        H["HR/Bill Admin UI: types sourceType + numeric sourceId<br/>by hand - no candidate list"] --> I["LeaveFinancialRevisionService.calculate()<br/>hasRole('FINANCE_ADMIN')"]
        I --> J["re-reads CURRENT RegularPayFixation/DaRateHistory<br/>as-of original effective date"]
        J --> K["LeaveFinancialRevision row, status=CALCULATED<br/>cumulative arrear = revised - original - prior"]
        K --> L["verify() - different person, hasRole('FINANCE_ADMIN')"]
        L --> M["approve() - third person<br/>status=DISBURSEMENT_PENDING"]
        M --> N{"isPayrollActive(payee)<br/>OR source.alwaysSupplementary()?"}
        N -->|payroll| F
        N -->|supplementary| G
        F --> O["onRunFinalized() / onEventDisbursed()<br/>writeArrearServiceBookEntry(), status=DISBURSED"]
        G --> O
    end
```

## 8. Existing EL Encashment Architecture (CURRENT STATE)

Source: `LeaveEncashmentService.java`, `LeaveEncashmentApplication.java`, `LeaveEncashmentController.java`, `V125__el_encashment_ceiling_and_withdrawal.sql`.

- Lifecycle: `apply()` → `hrApprove()` (Gate 1) → `financeApprove()` (Gate 2, debits EL, marks payroll-eligible, writes the sanction Service Book entry) → `routeToSupplementaryIfNonActive()`.
- EL debited at Gate 2 (Finance approval), not at `apply()` — apply() only *reserves* the balance.
- Annual opportunity consumed by `enforceOncePerCalendarYear()`, checked at `apply()` time against every not-rejected, not-withdrawn `IN_SERVICE_EL` application in the calendar year.
- Withdrawal (`withdrawnAt`/`withdrawalReason`, V125): allowed only while both `hrApprovalStatus` and `financeApprovalStatus` are PENDING; enforced in code and by DB CHECK `ck_leave_encashment_withdrawal_pre_sanction`.
- Financial calculation ownership: `LeaveEncashmentService.applyEmolumentsSnapshot()` computes and **freezes** (`basicPayApplied`, `daAmountApplied`, `payDivisor`, `calcFormulaVersion`, `calcEffectiveDate`) the pay basis at `apply()` time — this frozen snapshot is exactly what `InServiceEncashmentRevisionSource.lockAndSnapshot()` later reads for arrear calculation.
- Current role checks: `LeaveEncashmentController` uses `hasRole('HR_ADMIN')` / `hasRole('FINANCE_ADMIN')` (legacy JWT-claim pattern) on every admin endpoint. Self-service endpoints use `@attendanceAggSec.canEvaluateFor(...)` / `isAuthenticated()`.
- Source traceability: `EmployeeServiceBook.linkLeaveSource(sourceType, sourceId, ledgerEntryId, financialEventId, revisionId)` — a five-part composite link, already designed to carry a revision id.

## 9. Existing Financial Revision Architecture (CURRENT STATE) — verified in depth

**Previous-report claims verified against actual source** (see §4 reconciliation, this is the detail):

| Question (from the brief) | Verified answer | Evidence |
|---|---|---|
| 1. What creates a revision? | `LeaveFinancialRevisionService.calculate(sourceType, sourceId, arrearType, revisionRef, revisionEffectiveDate, makerEmployeeId, remarks)` — one call, one source transaction | `LeaveFinancialRevisionService.java:60-90` |
| 2. Automatic/manual/HR/Finance/API? | **Manual, API-driven, Finance-role only.** The HR/Bill UI form requires a human to type the exact numeric `sourceId` — there is no candidate discovery | `LeaveFinancialProcessingPage.tsx:50,79` ("Source id" free-text input); `LeaveFinancialRevisionController.java:48` `hasRole('FINANCE_ADMIN')` |
| 3. Source transaction? | One `LeaveRevisionSource` (currently 2 implementations) per call, identified by `(sourceType, sourceId)` | `LeaveRevisionSource.java` |
| 4. Transaction types supported? | Exactly two `source_type` values, **DB-enforced**: `IN_SERVICE_EL_ENCASHMENT`, `TERMINAL_LEAVE_ENCASHMENT` | `V109` `ck_leave_revision_source CHECK(source_type IN (...))` |
| 5. Leave-specific? | Yes, entirely — both sources are EL/HPL encashment sources; nothing generic beyond the `LeaveRevisionSource` Java interface | confirmed by reading both implementations |
| 6. DA enhancement? | **Partially** — a generic `arrear_type = 'DA_REVISION'` exists, but nothing distinguishes "DA enhancement" from any other DA-rate change, and there is **no bulk/exercise concept** at all | `ck_leave_revision_type CHECK(arrear_type IN ('DA_REVISION','PAY_REVISION','CORRECTION'))` |
| 7. Pay Revision? | Same generic mechanism as DA (`arrear_type='PAY_REVISION'`), same recalculation code path | `LeaveFinancialRevisionService.calculate()` — no type-specific branching beyond the label |
| 8-11. Retrospective promotion / pay fixation / increment / Basic correction? | **NOT_FOUND as named types.** All four would have to be shoehorned into the single generic label `CORRECTION` — the DB CHECK constraint has no room for them as distinct values today | `V109` line 58 |
| 12. Effective date? | Yes — `revisionEffectiveDate` and `originalEffectiveDate`, both required, both used in calculation and in the "must cover" validation | `LeaveFinancialRevision.java`, `calculate()` line 70 |
| 13. Implementation date? | **NOT_FOUND.** No column, no field, anywhere in the entity or migration | grep of the full entity + `V109` DDL |
| 14. Order/revision reference? | Yes — `revisionRef` (free string), part of the uniqueness key | `V109` `uq_leave_financial_revision_identity` |
| 15. Candidate retrieval? | **NOT_FOUND.** No endpoint, no query, no method retrieves "every encashment potentially affected by X" | full read of controller + service |
| 16-17. Select all / individual? | **NOT_FOUND.** `calculate()` takes exactly one `sourceId`; there is no batch/bulk endpoint | controller has exactly 4 endpoints: GET list, POST calculate (single), PATCH verify, PATCH approve, PATCH reject |
| 18. Tranches? | **NOT_FOUND.** No grouping concept exists | same |
| 19. CANDIDATE vs PAYABLE distinction? | **NOT_FOUND.** `calculate()` immediately persists a full `LeaveFinancialRevision` row in CALCULATED status — there is no lighter-weight "candidate" record a user can browse before committing | `calculate()` itself |
| 20. Original transaction snapshot preserved? | **Yes, and well** — `frozen_el_days/hpl_days/original_basic/original_da_rate/original_entitlement` are all persisted, `updatable=false` at the JPA level | `LeaveFinancialRevision.java` fields |
| 21-22. Revised entitlement / differential? | Yes — `LeaveFinancialRevisionService.entitlement()` (static), `arrear = revisedTotal - originalEntitlement - prior` | `calculate()` line 79-84 |
| 23. Subtracts prior settlements? | **Yes, correctly** — `prior` sums every non-REJECTED, non-REVERSED prior revision's `arrearAmount` for the same source, exactly matching the brief's target formula | `calculate()` line 80-83; test `twoSuccessiveRevisions_doNotDoublePay` |
| 24-25. Sequential / overlapping revisions? | **Yes, structurally supported** — the cumulative sum is type-agnostic; a DA arrear and a later CORRECTION arrear on the same source both stack correctly | same test + `rejectedPriorArrearDoesNotCountTowardCumulative` |
| 26. Prevents double payment? | Yes, in three independent layers: (a) Java cumulative math, (b) DB CHECK `ck_leave_revision_cumulative` recomputing the same arithmetic, (c) uniqueness on `(source_type, source_id, arrear_type, revision_ref)` making a duplicate `calculate()` call idempotent (`duplicateRevisionRetry_returnsExistingWithoutSecondRow`) | `V109` lines 56, 62; test file |
| 27. Maker-checker? | Yes — three **distinct people** required, enforced in Java (`verify()`/`approve()`) **and** by DB CHECK `ck_leave_revision_maker_checker` | `V109` line 63-65; test `makerCheckerIsEnforced` |
| 28-30. Who is maker/verifier/approver? | Whichever authenticated principal calls `calculate()` / `verify()` / `approve()` — the role requirement is identical (`FINANCE_ADMIN`) for all three; distinctness is enforced by **comparing employee identity**, not by separate roles | `LeaveFinancialRevisionController.java` `@PreAuthorize` on every method |
| 31-37. Roles/permissions used? | **`hasRole('FINANCE_ADMIN')` on every endpoint, confirmed by a reflection-based regression test that pins this exact string.** `HR_ADMIN`, `HR_MAKER_BILL`, `HR_ADMIN_BILL`, `FIN_MAKER_DISB`, `FIN_ADMIN_DISB` are **not referenced anywhere** in this controller/service | `LeaveFinancialRevisionController.java`; test `financialApprovalEndpointsRequireFinanceRoleOnly` (asserts `p.value()).isEqualTo("hasRole('FINANCE_ADMIN')")` for every method) |
| 38. Scope/BOLA? | **NOT_FOUND at the revision layer** — `hasRole('FINANCE_ADMIN')` is a blanket ALL_JCI-equivalent check; there is no `@rbac.hasPermissionInScope` call anywhere in this controller | confirmed absent by reading the controller |
| 39. Cancellation/reversal? | **Partial and precisely bounded**: `reject()` works pre-approval only (CALCULATED/VERIFIED). Once DISBURSEMENT_PENDING/DISBURSED, **no code path in `LeaveFinancialRevisionService` ever transitions a revision to REVERSED** — `LeaveFinancialRevisionStatus.REVERSED` is a defined enum value with **zero writers** anywhere in the codebase (confirmed by grep: the only reference is a read-side filter exclusion). By contrast, `SupplementaryDisbursementService.reverse()` **does** work, but only reverses the downstream payment wrapper, not the underlying `LeaveFinancialRevision`/`LeaveFinancialEvent`. A Payroll-disbursed arrear (never routed through Supplementary) has **no reversal path at all** | grep across `backend/src`; `SupplementaryDisbursementService.java:104-113` |
| 40. Payment routing? | `approve()` calls `SupplementaryDisbursementService.isPayrollActive(r.getEmployee())`; `alwaysSupplementary()` on the source overrides it (terminal is always Supplementary) | `LeaveFinancialRevisionService.approve()` line 121 |

Also verified directly: `LeaveFinancialRevisionStatus.APPROVED` is likewise a defined-but-never-set enum value (`approve()` sets `DISBURSEMENT_PENDING` directly, skipping `APPROVED`) — both `APPROVED` and `REVERSED` are vestigial states in the current model.

**DB-level hard constraints worth flagging precisely** (`V109`):
- `ck_leave_revision_amount CHECK(arrear_amount > 0)` — the schema makes it **structurally impossible** to ever persist a zero or negative differential as a revision row, not merely unhandled in application code.
- `ck_leave_revision_type` / `ck_leave_revision_source` — both are closed enumerations at the DB layer; adding a new arrear type or a new source type requires a schema migration, not just a Java-side extension, even though `LeaveRevisionSource` itself is a clean plugin interface.

## 10. Existing Payroll/Supplementary Routing (CURRENT STATE)

`SupplementaryDisbursementService.isPayrollActive(Employee e)` returns `PAYROLL_ACTIVE.contains(e.getStatus())` where `PAYROLL_ACTIVE = {ACTIVE, ON_PROBATION, ON_LEAVE, SUSPENDED}`. Everything else (`RETIRED, RESIGNED, DECEASED, TERMINATED, INACTIVE`) routes to Supplementary. This is **not** a naive `status == ACTIVE` check — it correctly includes ON_PROBATION/ON_LEAVE/SUSPENDED as still-payroll-eligible. It is a single static predicate, consumed identically by `LeaveEncashmentService.routeToSupplementaryIfNonActive()` and `LeaveFinancialRevisionService.approve()`/`routePendingForNonActive()`. The **system** chooses the route (not HR/Bill, not Finance) — no human ever picks Payroll vs Supplementary. Duplicate-route prevention: `SupplementaryDisbursement.createFor()` is idempotent on `sourceType:sourceId:eventId`, and a `LeaveFinancialEvent` can only be `ingestInto()` a Payroll run while `status==PENDING`, so the same event cannot simultaneously enter both channels (verified by test `payeeWhoSeparatesAfterApproval_isStrandedNoMore_routedAtPayrollTime`).

## 11. Existing RBAC / Authority Model (CURRENT STATE)

**Current authority matrix:**

| Action | Endpoint | Current role check | Current service check | Current scope check | Target owner | Gap |
|---|---|---|---|---|---|---|
| Apply for encashment | `POST .../self-service/leave/encashment` | `@attendanceAggSec.canEvaluateFor` | ownership | SELF | Employee | none |
| Withdraw encashment | `PATCH .../self-service/leave/encashment/{id}/withdraw` | `isAuthenticated()` | ownership (`callerEmployeeId` match) | SELF | Employee | none |
| HR-approve encashment | `PATCH .../admin/leave/encashment/{id}/hr-approve` | `hasRole('HR_ADMIN')` | not-applicant | none | HR/Pers | legacy role, no `HR_ADMIN_PERS` mapping, no scope |
| Finance-approve encashment | `PATCH .../admin/leave/encashment/{id}/finance-approve` | `hasRole('FINANCE_ADMIN')` | not-applicant, not-same-as-HR-approver | none | HR/Bill or Finance (undecided) | legacy role, no scope |
| Calculate arrear | `POST .../admin/leave/financial-revisions` | `hasRole('FINANCE_ADMIN')` | source lock + uniqueness | none | HR/Bill (maker) | **no `HR_MAKER_BILL` mapping; no permission code exists for this action at all** |
| Verify arrear | `PATCH .../{id}/verify` | `hasRole('FINANCE_ADMIN')` | verifier ≠ maker | none | HR/Bill (checker) or Finance | same |
| Approve arrear | `PATCH .../{id}/approve` | `hasRole('FINANCE_ADMIN')` | approver ≠ maker, ≠ verifier | none | HR/Bill (checker) or Finance | same |
| Prepare supplementary disbursement | `PATCH .../supplementary-disbursements/{id}/authorize` etc. | `@rbac.hasPermission(..., 'DISBURSEMENT_PREPARE'/'DISBURSEMENT_AUTHORIZE')` | maker ≠ authorizer | none (`hasPermission`, not `hasPermissionInScope`) | Finance | **already DB-backed** — the one endpoint in this whole area on the modern model |

**Confirmed via direct grep of `B117`/`V94`/`V97`:** `HR_MAKER_BILL`/`HR_ADMIN_BILL` hold only `PAYROLL_VIEW/PREPARE/FINALIZE/REVERSE` and `PAYROLL_MASTER_*` permissions — **nothing arrear-specific exists in the permission catalogue at all**. `FIN_MAKER_DISB`/`FIN_ADMIN_DISB` hold `DISBURSEMENT_PREPARE/AUTHORIZE/REVERSE`, already wired to `SupplementaryDisbursementController`. So the gap is two-layered: (1) the controller still uses legacy roles, **and** (2) even the target permission codes for "calculate/verify/authorize an arrear" don't exist yet in any migration.

`RbacSecurity` (the modern DB-backed evaluator) supports `hasPermission`, `hasPermissionAllJci`, `hasPermissionInScope(auth, code, targetEmployeeId)` with scopes `SELF/OFFICE/HO/ALL_JCI/REGION` (REGION always denies — no backing org entity). This is the correct mechanism to target for a future arrear framework's BOLA checks (target = the payee employee of the candidate/exercise item), but it is currently **unused** by anything in this feature area except `SupplementaryDisbursementController`.

## 12. Existing Service Book Boundary (CURRENT STATE)

Two separate posting paths exist, both idempotent, by different mechanisms:

1. **`LeaveServiceBookPostingService`** (Gate C, frozen) — owns leave-application sanction/cancellation entries and the two encashment/terminal **reversal** compensating entries. Idempotency: row lock + `existsByLeaveSourceTypeAndLeaveSourceIdAndEventType` + DB unique index `uq_service_book_leave_source`.
2. **`LeaveFinancialRevisionService.writeArrearServiceBookEntry()`** (private method, inside the revision service itself — does **not** delegate to (1)) — owns the arrear **disbursement** entry. Idempotency: guarded by the revision's own status (`if (r.getStatus() != DISBURSED) r.disbursed(...)`), independently backstopped by the same `uq_service_book_leave_source` unique index, whose third key column is `COALESCE(leave_revision_id, 0)` — this is precisely how an arrear entry and the original sanction entry can coexist as **two distinct rows sharing the same `(leave_source_type, leave_source_id)`**, distinguished by `leave_revision_id` (NULL/0 for the original, the revision's own id for the arrear), without a uniqueness violation and without ever being "a second EL Encashment sanction event."

**Target principle from §9 of the brief ("a monetary arrear must not become a second EL Encashment Service Book event") is already satisfied by the current architecture** — verified by the composite-key design in `V109` and directly by test `payrollIngestionAndDisbursementAreIdempotent_serviceBookWrittenOnce_noLeaveDebitInEntry` (asserts `getLeaveLedgerEntryId()).isNull()` and remarks containing "NO leave debit"). Note the arrear entry's `eventType` **is the same string** as the original sanction (`EARNED_LEAVE_ENCASHABLE`, via `InServiceEncashmentRevisionSource.serviceBookEventType()`) — the two are distinguished by the revision-id key component, not by a different event-type label.

---

## 13. Previous Claude Discovery — Claims Verified/Corrected

| Claim | Classification | Note |
|---|---|---|
| Generic maker-verifier-approver arrear engine, covers in-service and terminal | VERIFIED_EXISTING | §9 |
| Cumulative/non-double-pay math exists | VERIFIED_EXISTING | §9 items 23-26; DB-enforced too |
| DB maker-checker protection exists | VERIFIED_EXISTING | `ck_leave_revision_maker_checker` |
| Payroll/Supplementary routing exists, reused by both flows | VERIFIED_EXISTING | §10 |
| HR/Bill-facing UI already exists | **PARTIALLY_EXISTING** | It exists and is functional, but is a *single-transaction* form (manual sourceId entry) — the previous report did not flag the absence of candidate/bulk/tranche capability, which this exercise found to be a complete gap |
| "approve() sets status to DISBURSEMENT_PENDING directly, APPROVED appears vestigial" | VERIFIED_EXISTING | Confirmed directly; `REVERSED` is *also* vestigial on `LeaveFinancialRevisionStatus`, a finding the previous report did not make |
| RBAC inconsistency (legacy roles vs unused DB-backed roles) | VERIFIED_EXISTING, and **extended**: this exercise additionally found that the *permission codes themselves* for arrear actions don't exist in the catalogue yet — not just a controller-wiring gap | §11 |
| "No dedicated PIMS status service; Employee.status consulted directly" | VERIFIED_EXISTING (re-confirmed by reading `SupplementaryDisbursementService`/`LeaveFinancialRevisionService` directly) | §10 |

No claim from the previous report was found to be **DIFFERENT_FROM_REPORTED** (wrong); one was **PARTIALLY_EXISTING** (UI exists but doesn't cover bulk/candidate workflows, which the previous report didn't examine since it wasn't in scope of that task).

---

## 14. Target Business Ownership

*(TARGET STATE — not implemented)*

- **HR/Pers**: owns EL entitlement/sanction, and the *origin* of DA enhancement/Pay Revision/promotion/pay fixation/increment/Basic Pay correction orders — i.e. the authoritative upstream HR fact. In current-code terms, this means: HR/Pers-owned processes are responsible for inserting the retroactively-effective `RegularPayFixation` / `DaRateHistory` rows that `LeaveFinancialRevisionService.calculate()` already reads — **this exercise found that the recalculation engine already depends entirely on those rows existing beforehand**, which mechanically *is* the "authorized upstream fact" boundary the brief asks for (§13/§22-25 of the brief), just not formally named or gated as such today.
- **HR/Bill**: TARGET owns the arrear exercise/financial-impact case lifecycle (create, retrieve candidates, select, tranche, verify, authorize) — CURRENT: this exact workflow (minus candidates/tranches) already exists but is gated on `FINANCE_ADMIN`, not `HR_MAKER_BILL`/`HR_ADMIN_BILL`.
- **System**: candidate retrieval (GAP — NEW_CAPABILITY), authoritative recalculation (REUSE — `LeaveFinancialRevisionService.calculate()`), differential (REUSE), duplicate prevention (REUSE), traceability (REUSE), routing (REUSE — `isPayrollActive`).
- **Finance**: financial processing + disbursement (REUSE — `SupplementaryDisbursementService`, Payroll ingestion).
- **Payroll/Supplementary**: unchanged, reused as-is.

## 15. Bulk Arrear Exercise (TARGET STATE)

```mermaid
flowchart TD
    A[HO/HR-Pers issues DA/Pay Revision order] --> B["HR/Bill creates Arrear Exercise<br/>orderReference, orderDate, effectiveDate,<br/>implementationDate?, remarks, status=DRAFT"]
    B --> C["System: Candidate retrieval<br/>NEW - query encashments/settlements<br/>with originalEffectiveDate covered by exercise"]
    C --> D["HR/Bill: select ALL / SELECTED / tranche"]
    D --> E["For each selected candidate:<br/>REUSE LeaveFinancialRevisionService.calculate()<br/>one call per source, unchanged"]
    E --> F[HR/Bill verifies - different person]
    F --> G[HR/Bill authorizes - third person]
    G --> H["REUSE: existing routing + Payroll/Supplementary + Service Book"]
```

`DA_ENHANCEMENT`, `PAY_REVISION` are the two confirmed bulk types. No DA-specific integration exists in current code beyond the generic `arrear_type='DA_REVISION'` label (§9 item 6) — note the brief's `DA_ENHANCEMENT` name does not match the existing DB value `DA_REVISION`; reconciling the name is an OPEN DECISION (§39).

The exercise-level entity (order reference, effective date, implementation date, status, createdBy) is **entirely new** — no such grouping exists today (§9 items 13-19 all NOT_FOUND).

## 16. Individual Financial Impact (TARGET STATE)

```mermaid
flowchart TD
    A["Authorized upstream event<br/>(promotion / pay fixation / increment / Basic correction)<br/>NOT owned by Arrear Management"] --> B["Authoritative pay fact recorded<br/>(new RegularPayFixation row, effectiveFrom = retro date)<br/>REUSE: this is exactly what calculate() already reads"]
    B --> C["FINANCIAL_IMPACT_PENDING surfaced to HR/Bill<br/>NEW - no such surfacing exists today"]
    C --> D["HR/Bill reviews candidate transactions<br/>NEW - candidate retrieval"]
    D --> E["REUSE: calculate() -> verify() -> approve()"]
```

`RETROSPECTIVE_PROMOTION`, `RETROSPECTIVE_PAY_FIXATION`, `RETROSPECTIVE_INCREMENT`, `BASIC_PAY_CORRECTION` are the four confirmed individual types. Mechanically, **all four are already computable by the existing engine** once a correctly-effective-dated `RegularPayFixation` row exists — the gap is not the calculation, it's (a) the DB CHECK constraint only allowing `CORRECTION` as a catch-all label today, and (b) no "FINANCIAL_IMPACT_PENDING" surfacing/notification mechanism exists to tell HR/Bill such an event happened.

**Fraud-prevention requirement (Basic Pay Correction, §25 of the brief):** already structurally satisfied by the current design, without being named as a control — `calculate()` has **no parameters for "old basic"/"new basic"**; it only ever re-derives the revised basic from the authoritative `RegularPayFixation` table via `fixations.findByEmployee_IdOrderByEffectiveFromAsc(...)`. HR/Bill cannot type an arbitrary revised-basic value into the arrear flow today, and the target design should preserve this property explicitly as a control, not merely as an accident of the current API shape.

## 17. Candidate Transaction Model (GAP)

NOT_FOUND anywhere in current code. Target: a lightweight query surface over `leave_encashment_application` (via a new repository query, e.g. "all `IN_SERVICE_EL` applications with `financeApprovalStatus=APPROVED` and `calcEffectiveDate` inside [window]") and `terminal_settlements` similarly, returning **candidates**, not `LeaveFinancialRevision` rows. Converting a selected candidate into an actual revision should still call the existing `calculate()` one at a time (per source) — REUSE at the transaction level, NEW_CAPABILITY at the listing level.

## 18. Selection / Tranche Processing (GAP)

NOT_FOUND. `calculate()`'s own uniqueness/duplicate-prevention (source+type+ref) already protects against the same transaction being processed twice *if* the orchestration layer always calls `calculate()` with the same `revisionRef` for retries of the same exercise — this is a reusable safety net, but **exercise-level bookkeeping of what's been selected/deferred/tranche-assigned is entirely new**.

## 19. EL Encashment Arrear Integration (TARGET, reconciled with §9)

```mermaid
flowchart TD
    A[Existing sanctioned EL Encashment] --> B["Financial revision / impact event<br/>(bulk or individual mode)"]
    B --> C["CANDIDATE - NEW"]
    C --> D["HR/Bill selection - NEW"]
    D --> E["REUSE: InServiceEncashmentRevisionSource.lockAndSnapshot()<br/>+ LeaveFinancialRevisionService.calculate()"]
    E --> F["Differential - REUSE"]
    F --> G["HR/Bill authorization - REUSE calculate/verify/approve,<br/>EXTEND RBAC to HR_MAKER_BILL/HR_ADMIN_BILL"]
    G --> H[Finance - REUSE]
    H --> I["Payroll / Supplementary - REUSE isPayrollActive()"]
    I --> J[Disbursement - REUSE]
```

This is already almost exactly the target flow described in the brief's §19 — the only genuinely new stages are C and D.

## 20-25. DA Enhancement / Pay Revision / Retrospective Promotion / Pay Fixation / Increment / Basic Correction

Covered in §15-16 above; see the gap matrix (§34) for per-item classification. No rules are invented here for any of the six types beyond what the existing generic calculation already computes mechanically.

## 26. Differential Calculation (VERIFIED_EXISTING)

`arrear = revisedTotal - originalEntitlement - prior`, DB-enforced (`ck_leave_revision_cumulative`). Matches the brief's target formula (§27) exactly: "CURRENT REVISED ENTITLEMENT − TOTAL RELEVANT AMOUNT ALREADY SETTLED = CURRENT DIFFERENTIAL", where "already settled" = `originalEntitlement + prior` (prior excludes REJECTED/REVERSED). No change needed.

## 27. Sequential / Overlapping Revisions (VERIFIED_EXISTING, mostly)

The cumulative model already supports this (§9 items 24-25). One caveat found: since `REVERSED` is unreachable on `LeaveFinancialRevisionStatus`, "overlapping revisions where a disbursed one must later be reversed and re-netted" is **not** something the current cumulative math has ever been exercised against — worth a dedicated OPEN DECISION (§39) before relying on it for a live production framework.

## 28. Exactly-Once / Idempotency (target checklist against current code)

| Control | Classification | Evidence |
|---|---|---|
| Duplicate revision exercise (bulk) | NOT_APPLICABLE today (no exercise concept exists) | — |
| Duplicate source transaction selection | VERIFIED_EXISTING at the transaction level (`calculate()` uniqueness) | `V109` `uq_leave_financial_revision_identity` |
| Same transaction in two active tranches | NOT_APPLICABLE (no tranche concept exists) | — |
| Double-click / API retry on calculate | VERIFIED_EXISTING | `duplicateRevisionRetry_returnsExistingWithoutSecondRow` |
| Concurrent authorization | VERIFIED_EXISTING | `approvalRetryIsIdempotent_singlePayable`; row lock via `findForUpdate` |
| Duplicate Finance forwarding | VERIFIED_EXISTING | `approve()` idempotent, guarded by status |
| Payroll + Supplementary double routing | VERIFIED_EXISTING | §10, test `payeeWhoSeparatesAfterApproval_isStrandedNoMore_routedAtPayrollTime` |
| Duplicate disbursement | VERIFIED_EXISTING | `onEventDisbursed()` guarded by revision status; `markPaid()` guarded by payment reference |
| Overlapping revision double payment | VERIFIED_EXISTING (see §27 caveat re: reversal) | cumulative math |

## 29. Finance Handoff (VERIFIED_EXISTING)

`approve()` → `LeaveFinancialEvent` (DISBURSEMENT_PENDING-equivalent) → routing → Payroll ingestion or Supplementary `createFor()` → disbursement → `onEventDisbursed()`. No competing Finance ledger would be created by a future orchestration layer that only adds exercise/candidate bookkeeping above this chain.

## 30. Payment Routing (VERIFIED_EXISTING) — see §10

## 31. RBAC / BOLA (TARGET vs CURRENT gap matrix)

See §11 for the full current matrix. Target:

| Layer | Target role | Current state |
|---|---|---|
| HR/Pers (Leave, upstream order origin) | `HR_MAKER_PERS`/`HR_ADMIN_PERS` | Not used by encashment controller (`HR_ADMIN` legacy used instead) |
| Bill/Arrear maker (calculate, select candidates) | `HR_MAKER_BILL` | Not used; no permission code exists |
| Bill/Arrear checker (verify, authorize) | `HR_ADMIN_BILL` | Not used; no permission code exists |
| Finance/Disbursement maker | `FIN_MAKER_DISB` | Already used by `SupplementaryDisbursementController` |
| Finance/Disbursement checker | `FIN_ADMIN_DISB` | Already used by `SupplementaryDisbursementController` |
| SYSTEM_ADMIN | none implicit | Confirmed: `financialApprovalEndpointsRequireFinanceRoleOnly` test explicitly checks `HR_ADMIN` doesn't get SYSTEM_ADMIN by name; no code grants SYSTEM_ADMIN any of these permissions |

BOLA: `RbacSecurity.hasPermissionInScope(auth, code, targetEmployeeId)` is the mechanism to use for scoping a future arrear candidate/exercise to the caller's office/HO/ALL_JCI grant — **currently unused** in this feature area.

## 32. Audit / Traceability

| Requirement | Current state |
|---|---|
| Revision creation, source order, effective date | FULL — `calculated_at`, `revision_ref`, `revision_effective_date` persisted |
| Implementation date entry/change | NONE — field doesn't exist |
| Candidate retrieval/selection/deselection/deferment | NONE — no candidate concept |
| Tranche creation | NONE |
| Recalculation, verification, authorization | FULL — `calculated_by/at`, `verified_by/at`, `approved_by/at` all persisted |
| Return/rejection | PARTIAL — `reject()` records status+reason in `remarks`, but overwrites remarks rather than appending an event log |
| Finance forwarding, route determination | FULL via `LeaveFinancialEvent` + `SupplementaryDisbursement` audit fields |
| Payment | FULL |
| Reversal/correction | PARTIAL — see §9 item 39 (Supplementary-side works, revision-side does not) |

## 33. Conceptual UI (TARGET)

`LeaveFinancialProcessingPage.tsx`'s existing "Arrears" tab (§9 §13) already provides: revision list with status filter, single-transaction calculate form, verify/approve/reject actions. **REUSE this page and its tab structure** for: PENDING VERIFICATION / PENDING AUTHORIZATION / FORWARDED TO FINANCE / PAID-HISTORY (already covered by status filtering on the existing list). **NEW sections needed**: BULK ARREAR EXERCISES, INDIVIDUAL FINANCIAL IMPACTS, CANDIDATE TRANSACTIONS, TRANCHES — none of these exist today even as read-only views.

---

## 34. Gap Analysis Matrix (mandatory deliverable)

| Capability | Current implementation | Source evidence | Current owner | Target owner | Classification | Required future change |
|---|---|---|---|---|---|---|
| EL Encashment base workflow | Two-gate apply/HR/Finance | `LeaveEncashmentService` | HR_ADMIN/FINANCE_ADMIN (legacy) | HR/Pers, HR/Bill | REUSE_AS_IS | none |
| 50% ceiling | Enforced at apply() | `LeaveEncashmentService.enforceMaximumEncashment` | Leave Engine | Leave Engine | REUSE_AS_IS | none |
| Pre-sanction withdrawal | V125, `withdraw()` | `LeaveEncashmentService.withdraw` | Employee | Employee | REUSE_AS_IS | none |
| LeaveFinancialRevision (entity+calc engine) | Full CRUD-ish lifecycle, cumulative math | `LeaveFinancialRevisionService` | Finance (legacy role) | System (calc) + HR/Bill (authorize) | EXTEND_EXISTING | RBAC re-wiring; possibly new `arrear_type`/`source_type` values |
| Financial revision creation | Single-transaction, manual sourceId | `calculate()` | Finance | HR/Bill | EXTEND_EXISTING | wrap with candidate discovery |
| DA Enhancement | Generic `DA_REVISION` label only | `V109` CHECK | n/a | HR/Pers origin, HR/Bill exercise | NEW_ORCHESTRATION | exercise entity, naming reconciliation |
| Pay Revision | Generic `PAY_REVISION` label only | same | n/a | same | NEW_ORCHESTRATION | exercise entity |
| Effective date | Exists | `LeaveFinancialRevision.revisionEffectiveDate` | n/a | n/a | REUSE_AS_IS | none |
| Implementation date | Absent | grep confirmed | n/a | n/a | NEW_CAPABILITY | new column + semantics decision |
| Order/reference | Exists (`revisionRef`) | same | n/a | n/a | REUSE_AS_IS | none |
| Candidate retrieval | Absent | controller has no such endpoint | n/a | System | NEW_CAPABILITY | new query + endpoint |
| Select all | Absent | same | n/a | HR/Bill | NEW_CAPABILITY | new orchestration |
| Individual selection | Absent (single manual sourceId is the closest analog) | same | n/a | HR/Bill | NEW_CAPABILITY | new orchestration |
| Tranche processing | Absent | same | n/a | HR/Bill | NEW_CAPABILITY | new orchestration |
| Candidate != payable | Absent (calculate() is immediately a payable-track row) | `calculate()` | n/a | System | NEW_CAPABILITY | new lightweight candidate model |
| EL recalculation | Fully generic, reusable | `InServiceEncashmentRevisionSource` + `calculate()` | System | System | REUSE_AS_IS | none |
| Cumulative differential | Correct, DB-enforced | `V109` `ck_leave_revision_cumulative` | System | System | REUSE_AS_IS | none |
| Prior-settlement deduction | Correct | `calculate()` `prior` sum | System | System | REUSE_AS_IS | none |
| Sequential revisions | Supported | tests | System | System | REUSE_AS_IS | none |
| Overlapping revisions | Supported for the forward case; reversal-then-renet untested (REVERSED unreachable) | §27 | System | System | EXTEND_EXISTING | resolve reversal semantics first (OPEN DECISION) |
| Maker-checker | Fully enforced, DB+Java | `V109`, tests | Finance (legacy role) | HR/Bill (maker/checker split) | EXTEND_EXISTING | RBAC re-wiring only — logic reused |
| HR/Pers authority | Not modeled as a gate on arrears (correctly out of scope — arrears never touch Leave sanction) | — | HR/Pers | HR/Pers (origin of upstream facts only) | NOT_REQUIRED | Arrear framework must not add a Leave-sanction gate |
| HR/Bill authority | Not implemented (Finance-role gate instead) | §11 | Finance (legacy) | HR/Bill | NEW_CAPABILITY (RBAC) | new permission codes + controller wiring |
| Finance authority | Implemented (as the sole role today) | §11 | Finance | Finance (narrowed to disbursement) | EXTEND_EXISTING | scope narrows once HR/Bill owns authorization |
| Payroll routing | Implemented, reused by both flows | `isPayrollActive` | System | System | REUSE_AS_IS | none |
| Supplementary routing | Implemented, reused | `SupplementaryDisbursementService` | System | System | REUSE_AS_IS | none |
| Service Book boundary | Satisfied by composite-key design | `V109` unique index | System | System | REUSE_AS_IS | none |
| PIMS upstream events | No dedicated integration; consumed implicitly via `RegularPayFixation`/`DaRateHistory` rows | §16 | HR/Pers (implicit) | HR/Pers | EXTEND_EXISTING | formalize "authorized upstream fact" gating, don't rebuild |
| Retrospective promotion | Mechanically supported, not named | §16 | n/a | HR/Bill (consume only) | EXTEND_EXISTING | new `arrear_type` value or category dimension |
| Retrospective pay fixation | Same | §16 | n/a | HR/Bill (consume only) | EXTEND_EXISTING | same |
| Retrospective increment | Same | §16 | n/a | HR/Bill (consume only) | EXTEND_EXISTING | same |
| Basic correction | Same, plus a real fraud-prevention property already present (no raw old/new basic input) | §16 | n/a | HR/Bill (consume only) | EXTEND_EXISTING | preserve the no-manual-basic-entry property explicitly |
| Audit trail | Strong for calc/verify/approve; absent for candidate/tranche/implementation-date-change | §32 | System | System | EXTEND_EXISTING | add audit for new orchestration concepts only |
| RBAC | Legacy roles on the two controllers that matter most here | §11 | Finance (legacy) | HR/Pers, HR/Bill, Finance (DB-backed) | BUSINESS_CONFIRMATION_REQUIRED | see Open Decision Register |
| BOLA | Not enforced at the revision layer | §11 | n/a | scoped by office/HO/ALL_JCI | NEW_CAPABILITY | wire `hasPermissionInScope` once RBAC is migrated |
| REGION scope | Inert, fails closed | `RbacSecurity` | n/a | n/a | NOT_REQUIRED (do not solve here) | none — explicitly deferred |
| Negative differential | Schema-level impossible to persist (`arrear_amount > 0` CHECK); `calculate()` throws `NO_ARREAR_DUE` for both zero and negative | `V109` line 61 | System (refuses) | BUSINESS_CONFIRMATION_REQUIRED | BUSINESS_CONFIRMATION_REQUIRED | see Open Decision Register |

---

## 35. Recommended Target Architecture

### OPTION C — Keep `LeaveFinancialRevisionService` as the transaction-level financial revision engine; add a thin Arrear Management / Financial Impact orchestration layer above it.

**Why (evidence-based, not brief-wording-based):**
1. The per-transaction calculation engine is **already generic, already tested (19/19), already DB-integrity-checked, and already extensible via the `LeaveRevisionSource` plugin interface** — nothing about candidate discovery, bulk selection, or exercise metadata requires touching this engine's internals. Option B (generalize/refactor it) would put 19 passing tests and three layers of DB integrity constraints at risk for a problem that isn't actually inside this class.
2. The missing capability — candidate retrieval, select-all/individual/tranche, exercise-level metadata (order ref, effective date, implementation date), FINANCIAL_IMPACT_PENDING surfacing — is a **different kind of concern** (population-scale campaign orchestration) than "calculate one transaction's differential" (which is what the class does today, correctly). Option A (extend the engine directly) would conflate these two concerns inside one class and one controller, the way `LeaveEncashmentController`/`LeaveFinancialRevisionController` already show signs of doing (a single controller handling both a single-employee action and an admin review queue).
3. `LeaveRevisionSource` is already the correct extension point for a future third/fourth source type (e.g., SALARY, §17 of the brief) — a new implementation of that interface, not a rewrite of the service, is how a new transaction type should be added.

**What is reused:** `LeaveFinancialRevisionService.calculate()/verify()/approve()/reject()`, its cumulative math, its maker-checker enforcement, its DB constraints, `LeaveRevisionSource` and both existing implementations, `SupplementaryDisbursementService.isPayrollActive()` and the whole routing/disbursement chain, the Service Book composite-key idempotency design, `LeaveFinancialProcessingPage.tsx`'s existing Arrears/Payroll/Supplementary tabs.

**What changes:** a new orchestration layer (new entity/entities for "Arrear Exercise" and "Candidate", new service, new controller, new UI sections) sits *above* the existing engine and calls it once per selected candidate, exactly as today's manual single-sourceId form already does — the orchestration layer automates and audits what a human currently has to do by hand, transaction by transaction. RBAC on the *existing* endpoints is re-wired to `HR_MAKER_BILL`/`HR_ADMIN_BILL` (with new permission codes) as part of this same effort, since the new orchestration layer's authorization boundary needs to be consistent with the engine's own.

**What remains untouched:** `LeaveEncashmentService`, Gate A/B/C (V121-V124), `LeaveServiceBookPostingService`, PIMS, Payroll computation internals.

**Migration impact:** new tables for exercise/candidate concepts; possibly widened CHECK constraints on `arrear_type`/`source_type` (or a new orthogonal categorization column, to avoid a breaking change to the existing 3-value enum) — see Open Decision Register; a new `implementation_date` column, semantics TBD.

**RBAC impact:** new permission codes (e.g. `ARREAR_CALCULATE`, `ARREAR_VERIFY`, `ARREAR_AUTHORIZE`, `ARREAR_EXERCISE_MANAGE`) granted to `HR_MAKER_BILL`/`HR_ADMIN_BILL`; `LeaveFinancialRevisionController` migrated off `hasRole('FINANCE_ADMIN')` — this **will** break the existing pinning test `financialApprovalEndpointsRequireFinanceRoleOnly`, which must be updated deliberately as part of that future work, not accidentally.

**UI impact:** new tabs/sections in `LeaveFinancialProcessingPage.tsx` (or a new dedicated "Arrear Management" page under HR/Bill) for exercises/candidates/tranches; existing Arrears tab's manual form becomes one way to reach `calculate()`, not the only way.

**Test impact:** all 19 existing `LeaveFinancialRevisionServiceTest` tests should continue to pass unmodified if the engine itself isn't touched; new test classes needed for the orchestration layer.

**Risks:** (a) RBAC re-wiring is a real behavior change to a production-adjacent controller and must be done carefully, with the pinning test updated in the same change, not left to drift; (b) the `arrear_type`/`source_type` CHECK-constraint question (widen vs. add a new column) needs a decision before any migration is written, or it will be designed twice.

---

## 36. Future Domain/Data Model — Conceptual Only

Not implemented. Conceptually: `arrear_exercise` (id, revision_type, order_reference, order_date, effective_date, implementation_date NULLABLE, remarks, status, created_by, created_at), `arrear_exercise_candidate` (exercise_id, source_type, source_id, selection_state: CANDIDATE/SELECTED/DEFERRED/TRANCHE_n, resulting `leave_financial_revision_id` NULLABLE until calculated). `leave_financial_revisions` gains, at most, a nullable `exercise_id` FK — its own columns are otherwise untouched.

## 37. Future API Requirements — Conceptual Only

Conceptually: `POST /arrear-exercises` (create, DRAFT), `GET /arrear-exercises/{id}/candidates` (system-computed), `POST /arrear-exercises/{id}/candidates/select` (all/selected/tranche), `POST /arrear-exercises/{id}/process` (invokes `LeaveFinancialRevisionService.calculate()` per selected candidate). Existing `/v1/admin/leave/financial-revisions/*` endpoints unchanged in shape, RBAC re-wired.

## 38. Future Test/UAT Requirements

Unit tests for candidate-query logic; orchestration-layer idempotency tests (duplicate exercise, duplicate candidate selection); RBAC regression tests replacing the current `hasRole('FINANCE_ADMIN')` pin; end-to-end DA-enhancement bulk-exercise scenario against Testcontainers PG16, reusing the existing isolated-DB harness.

## 39. Migration Considerations

Next free Flyway version is **V126** at the time of this exercise (V125 is the current highest) — **future implementation must re-check this**, not assume V126 is still free. New tables, possibly a widened or orthogonal `arrear_type`/`source_type` model, new `implementation_date` column, new permission codes and role-permission grants for `HR_MAKER_BILL`/`HR_ADMIN_BILL`. No migration is created by this exercise.

## 40. Open Decision Register

| Item | Status | Note |
|---|---|---|
| `IMPLEMENTATION_DATE_CUTOFF_SEMANTICS` | BUSINESS_CONFIRMATION_REQUIRED | No implementation-date field exists at all today; inclusive/exclusive semantics have no precedent in current Payroll code that this exercise found |
| `NEGATIVE_FINANCIAL_DIFFERENTIAL_HANDLING` | BUSINESS_CONFIRMATION_REQUIRED | Schema actively prevents persisting one (`arrear_amount > 0`); `calculate()` throws `NO_ARREAR_DUE` for both zero and negative alike, no distinction, no recovery mechanism |
| `ENCASHMENT_CEILING_REVALIDATION_AT_SANCTION` | RESOLVED_BY_EXISTING_IMPLEMENTATION (per V125 doc, `docs/leave/EL_ENCASHMENT_AND_ARREAR.md` §2) | Evaluated once at `apply()`, consistent with the pre-existing frozen-pay-snapshot pattern; not re-derived at sanction |
| `SANCTIONED_ENCASHMENT_REVERSAL_ANNUAL_ELIGIBILITY` | BUSINESS_CONFIRMATION_REQUIRED | `reverseApproved()` does not restore the consumed annual opportunity (pre-existing behavior, unexamined by any task to date) |
| `PAY_REVISION_SIMULATOR_INTEGRATION` | FUTURE_IMPLEMENTATION_DECISION | Out of scope entirely; boundary noted in §21/§16 |
| `ADDITIONAL_ARREAR_TRANSACTION_TYPES` (e.g. SALARY) | FUTURE_IMPLEMENTATION_DECISION | `LeaveRevisionSource` is the correct extension point; DB CHECK on `source_type` would need widening |
| `REGION_SCOPE` | BUSINESS_CONFIRMATION_REQUIRED_FAIL_CLOSED (unchanged) | Explicitly not solved here, per instruction |
| `LEGACY_ROLE_TO_DB_RBAC_MIGRATION` | BUSINESS_CONFIRMATION_REQUIRED | User previously declined this migration for the EL Encashment task's own scope (minimum-diff decision); a future Arrear Management implementation **cannot** avoid it, since `HR_MAKER_BILL`/`HR_ADMIN_BILL` are the brief's own named target roles and currently hold zero arrear-relevant permissions |
| `ARREAR_TYPE_TAXONOMY` (new, found during this exercise) | BUSINESS_CONFIRMATION_REQUIRED | Whether the six target revision types become six new DB enum values (breaking-ish CHECK widening) or stay under existing generic labels (`DA_REVISION`/`PAY_REVISION`/`CORRECTION`) with a new orthogonal categorization column for reporting/UI purposes |
| `LeaveFinancialRevisionStatus.REVERSED`/`APPROVED` vestigial states (new, found during this exercise) | BUSINESS_CONFIRMATION_REQUIRED | Whether a future framework needs a working reversal path for a *disbursed* arrear (currently impossible for Payroll-routed arrears), or whether this is deliberately out of scope like it is today |

## 41. Future Implementation Phases (evidence-based sequencing)

Given the evidence, the brief's suggested phase order is largely correct but Phase 2 (existing-engine integration) is nearly free — it's already integrated by design, so it collapses into Phase 1:

1. Arrear Exercise / Candidate domain model + orchestration service (the actual new work).
2. HR/Bill bulk exercise UI: candidate list, select-all/individual/tranche, wired to the *existing, unchanged* `calculate()`.
3. RBAC re-wiring: new permission codes, `HR_MAKER_BILL`/`HR_ADMIN_BILL` on both the existing and new endpoints, update the pinning test deliberately.
4. DA Enhancement as the first bulk type end-to-end (reuses `arrear_type='DA_REVISION'` unless the taxonomy decision says otherwise).
5. Individual Financial Impact types (promotion/pay-fixation/increment/Basic correction) — resolve the taxonomy decision first, since all four currently collapse to `CORRECTION`.
6. Negative-differential and reversal-of-disbursed-arrear decisions resolved, then implemented if confirmed.
7. Pay Revision Simulator integration boundary (separate task).
8. Additional transaction types (SALARY etc.) via new `LeaveRevisionSource` implementations.
9. Integrated UAT.

## 42. Acceptance Criteria

A future implementation should be considered complete only when: every item classified NEW_CAPABILITY or NEW_ORCHESTRATION in §34 is delivered without modifying the REUSE_AS_IS items' behavior; the RBAC re-wiring passes an updated, deliberate version of `financialApprovalEndpointsRequireFinanceRoleOnly`; all Open Decision Register items are either resolved by the business or explicitly still deferred (never silently guessed); Gate A/B/C and V121-V125 remain unchanged; a clean PG16 bootstrap through the new migration(s) succeeds.

## 43. Appendix — Existing Source Evidence Index

- `backend/src/main/java/in/gov/jci/hrms/service/LeaveFinancialRevisionService.java`
- `backend/src/main/java/in/gov/jci/hrms/controller/LeaveFinancialRevisionController.java`
- `backend/src/main/java/in/gov/jci/hrms/entity/LeaveFinancialRevision.java`, `LeaveFinancialEvent.java`, `LeaveFinancialRevisionStatus.java`, `LeaveFinancialEventStatus.java`
- `backend/src/main/java/in/gov/jci/hrms/service/LeaveRevisionSource.java`, `InServiceEncashmentRevisionSource.java`, `TerminalEncashmentRevisionSource.java`
- `backend/src/main/java/in/gov/jci/hrms/service/SupplementaryDisbursementService.java`
- `backend/src/main/java/in/gov/jci/hrms/service/LeaveServiceBookPostingService.java`
- `backend/src/main/java/in/gov/jci/hrms/security/RbacSecurity.java`
- `backend/src/main/resources/db/migration/V109__leave_financial_revisions_and_encashment_snapshot.sql`
- `backend/src/main/resources/db/migration/B117__authoritative_baseline.sql` (role/permission seed grep)
- `backend/src/main/resources/db/migration/V94__rbac_core_schema.sql`, `V97__payroll_master_and_establishment_permissions.sql`
- `backend/src/test/java/in/gov/jci/hrms/service/LeaveFinancialRevisionServiceTest.java` (all 19 methods read directly)
- `frontend/src/pages/hr/LeaveFinancialProcessingPage.tsx`
- `frontend/src/types/api.ts` (`LeaveFinancialRevisionResponse`, `SupplementaryDisbursementResponse`)
- `backend/src/main/java/in/gov/jci/hrms/service/LeaveEncashmentService.java`, `entity/LeaveEncashmentApplication.java`, `controller/LeaveEncashmentController.java`, migration `V125__el_encashment_ceiling_and_withdrawal.sql`, `docs/leave/EL_ENCASHMENT_AND_ARREAR.md` (prior task's own baseline record)
