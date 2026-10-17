# Leave Accrual Engine — new-joiner credit, annual and half-yearly credit

Migration: **V121** (forward-only; B117 and V1–V120 untouched). Shared `jcihrms` was not used for testing; every scenario ran on disposable `jcihrms_it_*` PostgreSQL 16 containers with synthetic employees.

## 1. Trigger and entitlement basis
* **Trigger = successful onboarding → Employee Code persisted.** `EmployeeService.create` (the single creation path of both the onboarding wizard and the direct API) publishes `EmployeeCodeGenerated` from the transaction that persists the employee. `LeaveInitializationEvents` writes a row into `leave_initialization_requests` **in that same transaction** (outbox: an employee cannot exist without a request; a rolled-back onboarding leaves neither request nor credit), then initialises **after commit**. If that fails or the process dies, the request stays `PENDING`/`FAILED` and is retried by a scheduler / by HR — never silently lost.
* **Entitlement basis = the Date of Joining (DOJ) in PIMS, never the code-generation date.** DOJ 20-09-2026 with the code generated on 24-09 or 10-10 gives identical credits. The posting keeps both: `effective_date`/`date_of_joining` = DOJ, `trigger_date` = the day the credit was initiated, `posted_at` = the real posting time (the ledger `entry_date` is the DOJ; `created_at` is never falsified). If the delay crossed a 1-Jan / 1-Jul, the later periods whose scheduled run happened before the employee existed are also credited (full credit, catch-up).
* Only **REGULAR** employees receive these entitlements (`NOT_ELIGIBLE` for CONTRACTUAL / OUTSOURCED / CASUAL, who keep their own policy-rule entitlements).
* **Migrated / existing employees are never initialised**: they have no request row (the event fires only for new employees), and a `LEGACY` / `RECONCILIATION_REQUIRED` statutory balance is never credited or rolled forward — they enter via LEGACY → RECONCILIATION_REQUIRED → VERIFIED → UNIFIED_ACTIVE (the separate take-on exercise).

## 2. Formulas (`LeaveCreditCalculator`, BigDecimal only)
| Head | Rule |
|---|---|
| **EL** joiner | 2.5 × **completed calendar months** left in the half-year. A joining month counts only if DOJ is the 1st. 20-Sep → Oct+Nov+Dec = 3 → **7.5**; 01-Sep → 4 → 10; 02-Sep → 3 → 7.5; 01-Jul → 15; 31-Dec → 0. Not rounded to an integer. |
| **HPL** joiner | 5/3 × completed months. 20-Sep → **5**; 01-Sep → 20/3 = 6.6667 (posted at the ledger precision, 4 decimals; `leave_balances` holds 8) |
| **CL** joiner (8/yr) | `round_half_up(8 × eligible_days / days_in_year)`; eligible days = DOJ … 31-Dec **inclusive** (the DOJ counts); 365 or 366 (leap) |
| **RH** joiner (2/yr) | same formula and rounding as CL with annual 2 |
| Nearest integer | standard positive HALF_UP; exactly .5 rounds up |
* **20-09-2026: EL = 7.5, HPL = 5, CL = 2 (8×103/365 = 2.26), RH = 1 (2×103/365 = 0.56).** (103 = 11 + 31 + 30 + 31 days.)
* Leap-year proof: 274 eligible days give RH 2 in 2027 (2×274/365 = 1.50) but 1 in 2028 (2×274/366 = 1.497).
* **CL/RH are non-accumulative Leave Card entitlements** — a row per calendar year, never carried forward, not encashable, never in the statutory EL/HPL accumulation (their rows stay outside the statutory authority states).

## 3. Scheduled events (`LeaveAccrualOrchestrator`)
| Date | Event |
|---|---|
| 01 Jan | CL 8 + RH 2 (regular employees in service), EL 15 + HPL 10 advance |
| 01 Jul | EL 15 + HPL 10 advance — **no** CL/RH |
| 30 Jun, 31 Dec | EL buffer reconciliation |
* Not cron-only: every credit is an idempotent posting recorded in `leave_credit_postings` / `statutory_leave_accrual_results`; the cron, a daily catch-up (property `hrms.leave.accrual.catch-up-enabled`, **off by default** so a development server on a shared database never credits by itself), an HR "run due" and a retry are the same safe operation.
* A new calendar year rolls each verified EL/HPL row into the next year's row first (permanent balance + buffer become the opening; a zero-delta `BALANCE_YEAR_CARRY_FORWARD` ledger marker keeps the provenance).

## 4. Preceding-half-year adjustments (`StatutoryLeaveAccrualService.compute`)
* **EL — policy 4.2.2(ii):** reduced by **1/10** of *EOL and/or dies-non* during the previous half-year, maximum **15**.
* **HPL — policy 4.2.3(iv):** reduced by **1/18** of the period of *dies-non / suspension treated as dies-non* during the preceding half-year, maximum **10**. **Ordinary EOL is NOT part of the HPL rule** (4.2.3(i) even counts EOL as HPL service). An earlier revision (and the pre-existing engine) applied EOL to HPL; that was wrong and is corrected — the two rules are kept apart in `StatutoryLeaveAccrualService.compute`.
* Sabbatical Leave removes its share of both credits (existing, unchanged).
* EOL comes from sanctioned Extraordinary Leave (existing; EL only). **Dies-non** = unauthorised absence taken from the **FINALISED payroll attendance snapshot** (unpaid ABSENT / HALF_DAY_ABSENT / MISSED_PUNCH / LWP-falling late-penalty days). Un-finalised or noisy punch data never reduces an entitlement; sanctioned Leave Without Pay is not dies-non.
* *Not available (HPL — and EL where it applies):* “suspension treated as dies-non” — the data model has no such marker (`RegularizationType` = REINSTATED / DISMISSED / COMPULSORILY_RETIRED). Reported as a concrete gap; nothing is invented.

**HPL ceiling:** the policy (4.2.3) defines **no accumulation ceiling** for HPL — the 300-day limit of 4.2.2(v) is an EL rule and the EL buffer reconciliation touches only EL. No HPL ceiling is imposed (tested: a 500-day HPL balance keeps growing).

## 5. EL buffer and the 300-day ceiling
If the permanent balance at the start of the half-year is 286 or more, the 15-day credit is posted into the **EL buffer**; leave is set off against the buffer first; at 30 Jun / 31 Dec `ElBufferReconciliationService` merges the buffer into the permanent balance up to 300 and lapses the rest (`EL_BUFFER_LAPSE`). Existing engine, verified and now scheduled (it had no caller before).

## 6. Idempotency and concurrency
* `leave_credit_postings` — **UNIQUE (employee, leave head, entitlement period)** (`CY_2026`, `JUL_DEC_2026`, `JAN_JUN_2027` …), whatever the event (`INITIAL_JOINING_CREDIT`, `ANNUAL_CREDIT`, `REGULAR_HALF_YEAR_CREDIT`). So an initial joining credit and the regular credit of the same half-year exclude each other; a duplicate delivery, a restart, a scheduler double-run and a concurrent attempt yield one credit. Rows are immutable (trigger); the ledger is immutable (existing trigger).
* Each posting is its own transaction under a transaction-scoped advisory lock on (employee, head, period) plus the database UNIQUE key as the final guard; the accrual run row is committed before any posting references it. One employee's failure is an audited exception and never stops the others.

## 7. Ledger and audit
Every credit is a ledger transaction (`INITIAL_JOINING_CREDIT`, `LEAVE_CARD_ANNUAL_CREDIT`, or the existing `EL/HPL_SEMI_ANNUAL_ACCRUAL`) carrying pre/post balance and buffer; the posting record keeps DOJ, trigger date, policy version (`JCI-ALMS-CREDIT-2026.1`), the calculation text, source and actor. `leave_accrual_audit_events` (append-only) records onboarding activation, initial credit, run, exception, duplicate suppression and DOJ correction; the actor is the authenticated user's name or the system process — never a credential.

## 8. Date-of-Joining correction
Before the initial credit is posted the corrected DOJ is simply used. After it is posted, a DOJ change that would change the entitlement raises a `leave_credit_correction_requirements` row (visible to HR, audited) — ledger rows are **never** rewritten or deleted. *Gap:* there is no automated resolution workflow that posts the compensating entries; that remains a reviewed manual correction.

## 9. Administration (`/api/leave-accrual`, permissions `LEAVE_ACCRUAL_VIEW` / `_RETRY` / `_RUN`)
List initialisations (Employee Code, name, DOJ, category, status, credits, exception, posted at — no internal id), preview a DOJ, retry a failed initialisation, run/re-run a **due** accrual (1 Jan / 1 Jul) or buffer reconciliation (30 Jun / 31 Dec), list DOJ corrections. Nothing accepts a balance; an arbitrary date or kind is refused. SYSTEM_ADMIN / SUPER_ADMIN hold none of these permissions.

## 10. Findings of the audit of the existing engine
* **Already correct:** EL/HPL new-joiner arithmetic (`creditFor`), the EL 1/10 (cap 15) reduction for EOL and Sabbatical (HPL's 1/18, cap 10 rule is dies-non only — see section 4), the buffer/ceiling reconciliation logic, unique `(employee, head, year, half)` result key, immutable ledger.
* **Defective / missing (fixed):** no new-joiner initial credit and no activation event; no CL/RH credit anywhere (`annual_quota` was only a master value); no year-row rollover, so a January run found no next-year rows and `LeaveApplication` failed with “no balance provisioned”; the buffer reconciliation and the scheduler had no owner (only a 00:00 cron on an in-transaction run whose duplicate handling aborted the PostgreSQL transaction); a concurrent run failed instead of converging; dies-non not counted; the legacy `ElAccrualService` (non-idempotent, day-prorated, uncalled) is now `@Deprecated` and must not be wired.
* **Remaining gaps (not invented):** suspension as dies-non; automated compensating entries for a posted-credit DOJ correction; the take-on of migrated balances (separate task).
