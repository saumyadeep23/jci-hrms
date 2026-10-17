# Supplementary Leave - JCI Leave Policy compliance

Authoritative source: `docs/leave_policy.pdf` - "The Jute Corporation of India Ltd - LEAVE POLICY", 16 scanned pages (cover, contents, printed pages 1-12, Annexure 1 leave record card, Annexure 2 sanction checklist). The PDF has no text layer; it was read page by page. **PDF page = printed page + 2.** Business decisions supplied after the first implementation are recorded as **CONFIRMED** below.

Implementation: `V118__supplementary_leave_policy_rules.sql` (immutable), `V119__supplementary_leave_business_confirmations.sql` (new rule versions, Leave Conversion, LND separation), `LeavePolicyService` / `LeavePolicyRepository` (rule engine), `LeavePolicyWorkflowService`, `LeaveSuperannuation` (central retirement calculation), `LeaveConversionService`, `LeaveAdvanceLiabilityService`, `LeaveServiceBookPostingService`, `ApprovedEolReductionProvider`, extensions of `LeaveApplicationService`, `LeaveValidationService`, `StatutoryLeaveAccrualService`, `ExitClearanceService`, `AlmsReportService`.

## 1. Architecture

| Layer | Mechanism |
|---|---|
| Rule values | `leave_category_rules` - effective-dated, one row per leave type x employment category x **version**. A policy change is a NEW version; the old one is RETIRED but stays readable and keeps governing the applications that snapshotted it (V119 supersedes SCL, Sabbatical, Adoption, LND, Contractual statutory, EOL, Casual Compensatory this way). |
| Accounting | `BALANCE` (own balance row, provisioned from the rule), `NON_DEBIT` (no balance, no ledger row; usage from applications), `ADVANCE_HPL` (Leave Not Due: immutable liability settled against later HPL credit). |
| Evidence | requirement rows by phase SUBMISSION / SANCTION / RESUMPTION with waiver / condition (`flag` or `detail=value`); enforced by the backend. |
| Authority | The already-implemented sanction-authority matrix (Manager and above and Regional Manager -> MD/CMD; below Manager O&M -> GM O&M; below Manager other HO -> Director Finance; field staff -> their Regional Manager), resolved dynamically through functional-role / PIMS data and snapshotted. **This task changed no authority code** (see section 4). |
| Combination | `leave_combination_allowlist` (CL only with SCL / RH). |
| Attendance | A sanctioned application is an `ON_LEAVE` day through the existing attendance pipeline; a CONVERTED application no longer is (only APPROVED counts), the converted application takes over. |
| Payroll | Leave publishes `pay_consequence`; UNPAID days -> loss-of-pay days; HALF_PAY / a conversion that changes the consequence -> `PAYROLL_INTEGRATION_PENDING`. |
| Service Book | EOL, LND, Educational, Sabbatical: one entry on sanction, one compensating `_CANCEL` entry on cancellation / conversion. |
| Audit / RBAC | `leave_application_actions` (evidence, clearance, resumption, conversion events with the authenticated actor). Permissions reused; `LEAVE_PERSONNEL_CLEARANCE` and `LEAVE_EVIDENCE_VERIFY` only. SYSTEM_ADMIN / SUPER_ADMIN hold none. |

## 2. CONFIRMED business decisions (previous confirmation items 1-14 resolved)

| # | Decision | Implementation |
|---|---|---|
| 1 | Sanction authority of Leave Not Due and Contractual statutory leave = the existing matrix; no separate hierarchy | V119 rule version 2: `authority_role_code = NULL`, `authority_confirmed = true`. Verified by `supplementaryCategories_allRouteThroughTheExistingSanctionResolver...` (every new category calls `LeaveSanctionAuthorityResolver.snapshot` exactly once at submission). EOL keeps the policy-named CMD role handed to the same resolver (Policy 4.2.5(b)). |
| 2 | **Superannuation baseline 58 years** (below-board-level JCI employees); last day of the month of the 58th birthday; **DOB on the 1st -> last day of the preceding month** | `LeaveSuperannuation.dateOf(dob)` reuses the project's `SuperannuationCalculator.lastDayRuleAnniversary`; the only parameter is the age. Date-only arithmetic. The persisted `employee_superannuation_details.superannuation_date` (DB trigger `fn_calculate_jci_superannuation_date`) yields the identical date for every non-Director (58, same 1st-of-month rule; Directors 60 / 5-year term are outside this policy); no stored value is overridden or rewritten. |
| 3 | Leave Not Due - temporary staff = regular recruit on probation with >= 1 year continuous service, never contractual / outsourced | PIMS status `ON_PROBATION` + category REGULAR + `date_of_joining` + 12 months; contractual / outsourced are rejected by category. Named illnesses required (TB, leprosy, cancer, mental illness, prolonged treatment). *PIMS attribute note: there is no confirmation-order date or probation-start date column; the status value `ON_PROBATION` is the authoritative probation flag and service is measured from the date of joining.* |
| 4 | Leave Not Due future-HPL ceiling | `min(360, floor(completedMonths(returnDate, superannuationDate) x 5 / 3))`, integer arithmetic (months x 5 first, then floor-divide by 3), `ChronoUnit.MONTHS` (partial month never rounded up), return date = end date + 1. Rejection `LND_EXCEEDS_FUTURE_HPL_ACCRUAL`; facts exposed by the preview (`superannuationDate`, `returnFromLeaveDate`, `completedMonthsToSuperannuation`, `futureHplAccruable`, `maxAdmissibleLnd`, `requestedDays`, `eligible`). All other LND rules preserved. |
| 5 | LND at separation | `flagForSeparation` records every outstanding liability as a `leave_advance_recovery_requirements` row (`PAYROLL_INTEGRATION_PENDING`) when the exit is initiated and again when the release order is finalised (which also writes a visible remark). The liability is preserved, no salary is touched, no recovery is calculated. The exit-clearance service HAS a hook, so **the guard is wired**; only the Payroll / Terminal Settlement *consumption* of the requirement is deferred (**PAYROLL_INTEGRATION_PENDING**). `SEPARATION_HOOK_PENDING_LATER_INTEGRATION` applies to that consumption only. |
| 6 | Special Casual Leave = full pay / on duty | `pay_consequence = PAID`; ground rules below. |
| 7 | SCL family planning | Vasectomy: 6 working days (Mon-Fri excluding gazetted holidays), 12 with a medical extension (medical-extension certificate at submission); tubectomy / laparoscopy: 14 days; procedure certificate before sanction. |
| 8 | SCL sports / cultural | National / State (sports) and Inter-PSU / Zonal (cultural) representation: 30 days a calendar year **each**, tracked per ground from the applications (no fake balance). |
| 9 | SCL election | Exactly 1 day, the polling day, franchise exercised outside the station (`pollingDate`, `outsideStation`). |
| 10 | SCL natural calamity / bandh / curfew | The leave must lie inside the notified shutdown period (`shutdownFrom` / `shutdownTo`); no numeric maximum; notification by the District Administration or Head of Office required at submission. |
| 11 | SCL differently-abled | 10 days a calendar year for conference / specialised training / assistive fitting. Eligibility = a **verified PWBD certificate** on the PIMS document record; there is no employee-level disability attribute, so absence of a verified certificate fails safe (`DIFFERENTLY_ABLED_NOT_ESTABLISHED`). |
| 12 | Union / Association activities | **OMITTED_FOR_NOW.** `leave_types.is_active = false`, rule RETIRED, new applications rejected (`LEAVE_TYPE_NOT_AVAILABLE`); configuration, history and audit stay readable. |
| 13 | Sabbatical | UNPAID, no pay or allowances; the absence earns neither EL nor HPL (`extra_params.noElHplAccrual`; `QualifyingLeaveReductionProvider.sabbaticalDays` plugs into the existing accrual reduction: the sabbatical share of the previous half-year removes the same share of the half-yearly credit). Age <= 54 (7.1.3) stays an independent exact-date condition; sanction through the existing matrix (an HoD is Manager-and-above); V115 self-approval does not apply. |
| 14 | Extraordinary Leave | Purpose-based / discretionary EOL: 5 years' service and 6-month minimum (academic fellowship <= 90 days). **Medical EOL (4.2.5(b)(i)) needs neither** but needs the medical certificate and either no other admissible leave (no EL / HPL at credit) or the staff's written request. The missing clause (viii) is a typographical gap. |
| 15 | Maternity / Paternity children | Existing surviving children (PIMS SON / DAUGHTER rows born before the delivery date) < 2: 0 or 1 accepted, 2+ rejected; the newborn is never counted (maternity accepts an optional `deliveryDate`). Maternity 26 weeks = 182 days; paternity 15 days. |
| 16 | Child Adoption window | `adoptionDate <= start <= end <= adoptionDate + 180 days` (the whole spell inside the window; no separate spell cap). |
| 17 | Educational Leave 6.3(b) | HARD BLOCK when `courseEnd + 3 years > superannuationDate` (exactly 3 years passes). Code `EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS`, message "Validation Failed: Applicant has less than 3 years of residual service prior to retirement at 58 years (Clause 6.3(b))." - rejected by the backend, not an overridable warning. |
| 18 | Casual Compensatory Leave | "Staff level" = non-executive: authoritative grade-scale cadre `STAFF` (employment-category scale code first for contractual / outsourced, else the designation's grade scale); never salary. Executive -> `NOT_STAFF_LEVEL`; unknown -> `CADRE_NOT_DETERMINABLE`. Off-day work >= 4 h, one leave per worked date, 7 a year kept. |
| 19 | Leave Conversion (Policy 14) | Section 3. |

## 3. Leave Conversion (Policy 14)

* **Request** (ESS, `POST /api/leave-conversions`, self only): original must be the requester's SANCTIONED leave; only after joining duty (recorded resumption date, else end date + 1); within 30 calendar days - **day 30 accepted, day 31 hard-blocked** (`CONVERSION_WINDOW_EXPIRED`); target must differ and not be RH / LWP / COMMUTED (dedicated flows).
* **Authority**: routed to the ORIGINAL sanctioning authority read from the immutable route snapshot (`leave_application_route_steps`, SANCTIONING_AUTHORITY) - never re-resolved; a leave without a snapshot fails safe (`CONVERSION_ROUTE_SNAPSHOT_MISSING`). Only that officer (LEAVE_APPROVE) can approve / reject; the applicant cannot.
* **Validation**: the target is validated for the ORIGINAL period exactly like a fresh application (structural rules, eligibility, service, limits, combination, evidence types) with the original excluded from the counts; the target balance is checked at approval.
* **Accounting**: on approval, in one transaction serialised on the original row - the original accounting is reversed by compensating entries (ledger reversal or balance-row credit; the original application / ledger rows are never edited or deleted), the original is closed as `CONVERTED`, the converted leave is created APPROVED and debited exactly once. Linkage: `converted_from_application_id`, `leave_conversion_requests.original_reversal_ledger_entry_id` / `new_debit_ledger_entry_id`. Duplicate conversion: unique index on live requests + `CONVERTED` status; concurrent approval: exactly one wins.
* **Payroll**: when the pay consequence changes, `leave_payroll_adjustment_requirements` records the change (**PAYROLL_INTEGRATION_PENDING**); finalised Payroll is never rewritten.
* **Link Officer**: the conversion is a retrospective decision by the original authority; the Link Officer requirement belongs to the sanction of the leave itself and is not re-applied.
* UI: employee panel (`LeaveConversionPanel`) on a sanctioned leave, authority inbox (`LeaveConversionInbox`) in the Sanction / Forwarding Workbench.

## 4. Sanction-authority verification

Existing `LeaveSanctionAuthorityResolver` reused by every supplementary category (test: submit of LND, Sabbatical, Contractual statutory, Outsourced, SCL, Paternity, Child Care, Casual Compensatory and EOL each calls the resolver exactly once; LND, Sabbatical and Contractual statutory carry no category-specific authority role). Conversion reuses the stored snapshot. **No general authority code, matrix or configuration was changed in this task** (the only category-specific input is the policy-named role handed to the same resolver - CMD for EOL and for a private visit abroad - introduced earlier).

## 5. Category inventory

| Category | Policy ref | Accounting | Pay | Status |
|---|---|---|---|---|
| CL, RH, EL, HPL, Commuted, Joining Time, 5-year absence cap, sanction procedure | 3-5, 4.2.1-4.2.3, 5, 16 | accepted | as policy | COMPLETE |
| Special Casual Leave | 4.2.1 | NON_DEBIT, ground rules | PAID | COMPLETE |
| Paternity, Maternity (182 d), Miscarriage (45 d), Child Care (730 d), Adoption | 4.2.4 | NON_DEBIT | PAID | COMPLETE |
| Leave Not Due | 4.2.5(a) | ADVANCE_HPL, ceiling, 360 d | HALF_PAY (PAYROLL_INTEGRATION_PENDING) | COMPLETE |
| Extraordinary Leave | 4.2.5(b) | NON_DEBIT, 5 years | UNPAID | COMPLETE |
| Educational Leave | 6 | NON_DEBIT | UNPAID | COMPLETE |
| Sabbatical Leave | 7 | NON_DEBIT, 730 d / 2 spells | UNPAID, no EL / HPL accrual | COMPLETE |
| Private visit abroad | 8 | overlay | as the leave | COMPLETE |
| Union / Association | 9 | - | - | **OMITTED_FOR_NOW** |
| Contractual leave, statutory leave, medical; Outsourced; Casual employees; Casual Compensatory Leave | 10-13 | BALANCE / NON_DEBIT | PAID | COMPLETE |
| Casual employees' 3 national holidays and Sundays | 13 | holiday calendar | - | NOT_APPLICABLE to Leave (Attendance Finalisation) |
| Leave conversion | 14 | compensating | adjustment requirement | COMPLETE |
| Rejoining / fitness, general rules | 15, 17 | - | - | COMPLETE / not system-enforceable |

## 6. Mismatches corrected earlier (V118)
Maternity 180 -> 182 days; CL and RH category eligibility; CL 5-day limit and allow-list combination; EL 300 days preparatory to retirement; HPL half pay; EOL reduction of EL / HPL credit; the policy's "CCL" (12) is Casual Compensatory Leave (`COMP_CL`), Child Care Leave keeps `CCL`.

## 7. Accepted deferred integrations (not business confirmations)

* PAYROLL_INTEGRATION_PENDING: consumption of HALF_PAY / conversion pay adjustments / LND recovery requirements by Payroll and Terminal Settlement.
* SEPARATION_HOOK_PENDING_LATER_INTEGRATION: only the Terminal Settlement *execution* of the recovery (the exit-clearance guard itself is wired).
* Dies-non was later sourced from the FINALISED attendance snapshot (see LEAVE_ACCRUAL_ENGINE.md). EL is reduced by EOL and/or dies-non (4.2.2(ii)); HPL by dies-non only (4.2.3(iv)); Sabbatical reduces both. Suspension treated as dies-non still has no data-model marker.
* Attendance Finalisation, full Attendance / Leave / Payroll integration, Balance Reconciliation, Service Book / configuration closure (Leave -> Service Book: see `SERVICE_BOOK_INTEGRATION.md`, Gate C), privileged browser UAT, HR sign-off, ALMS Security Gate, production readiness.

## 8. Remaining business confirmations
NONE. (Conversion of leave, LND authority and ceiling, temporary staff, SCL values, Sabbatical pay, EOL scope, children counts, adoption window, staff level and the 58-year baseline are all confirmed above; Union / Association is OMITTED_FOR_NOW by decision.)

## 9. Tests
Backend (disposable `jcihrms_it_*`): `LeaveSuperannuationTest` (12 pure), `LeavePolicyFamilyLeaveIT` (12), `LeavePolicyLongAbsenceIT` (13), `LeavePolicyOtherCategoriesIT` (15), `LeavePolicyConfirmationsIT` (17), `LeaveConversionIT` (9), `LeavePolicyEndToEndIT` (2, HTTP + real RBAC); `TerminalLeaveP4IT` now creates its own synthetic IDA DA-rate fixture (the B117 baseline deliberately seeds no DA history). Frontend: `LeavePolicyPanel.test.tsx` (12), `LeaveConversion.test.tsx` (7). `CleanDatabaseBootstrapIT`: EMPTY -> B117 -> V118 -> V119 -> Hibernate validate -> Spring context.
