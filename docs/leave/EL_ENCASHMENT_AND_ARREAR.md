# EL Encashment + Arrear payment workflow

Most of this workflow already existed before this task; this document records what was already
implemented, what this task added, and the CONFIRMED business rules. See section 4 for what was
genuinely new.

Implementation: `LeaveEncashmentService` / `LeaveEncashmentController` (in-service two-gate
encashment), `LeaveFinancialRevisionService` / `LeaveFinancialRevisionController` (generic
retrospective-pay/arrear engine, covers both in-service and terminal EL/HPL), `SupplementaryDisbursementService`
(Payroll-vs-Supplementary routing decision), `LeaveServiceBookPostingService` (Gate C posting,
frozen - not touched by this task), `LeaveFinancialProcessingPage.tsx` (HR/Bill dashboard:
Arrears / Payroll Leave Payments / Supplementary Disbursement tabs), `LeaveEncashmentPage.tsx`
(employee-facing claim + HR/Finance gate review UI).

## 1. Architecture (already built)

| Layer | Mechanism |
|---|---|
| In-service encashment | Two-gate workflow: `apply()` reserves EL -> `hrApprove()` (Gate 1) -> `financeApprove()` (Gate 2, debits EL, marks payroll-eligible, writes the Service Book sanction entry). |
| Arrear engine | `LeaveFinancialRevisionService`: generic maker-verifier-approver (CALCULATED -> VERIFIED -> DISBURSEMENT_PENDING -> DISBURSED), cumulative non-double-pay math, DB-enforced maker != verifier != approver (`ck_leave_revision_maker_checker`, V109). Identifies arrears from `InServiceEncashmentRevisionSource` (frozen pay snapshot of an approved in-service claim) and `TerminalEncashmentRevisionSource` (an approved/disbursed terminal settlement). It never re-sanctions leave, never debits EL, never consumes a second annual opportunity. |
| Payment routing | Single decision point: `SupplementaryDisbursementService.isPayrollActive(Employee)` - ACTIVE/ON_PROBATION/ON_LEAVE/SUSPENDED -> Payroll; everything else (RETIRED/RESIGNED/DECEASED/TERMINATED/INACTIVE) -> Supplementary Disbursement. Terminal arrears are always routed to Supplementary regardless of status. Both the original encashment and every arrear call through this same predicate - there is no per-feature hardcoded routing. |
| Service Book | `LeaveServiceBookPostingService` (encashment sanction + reversal) - 3-layer idempotency (row lock, `existsBy...` check, DB unique index `uq_service_book_leave_source`). An arrear is a financial consequence of the same leave event, so it never creates a second Service Book encashment event. |
| RBAC | `HR_MAKER_PERS`/`HR_ADMIN_PERS`/`HR_MAKER_BILL`/`HR_ADMIN_BILL`/`FIN_MAKER_DISB`/`FIN_ADMIN_DISB` exist as seeded DB-backed roles (B117 baseline) but the encashment/revision controllers still gate on the legacy `hasRole('HR_ADMIN'/'FINANCE_ADMIN')` JWT-claim pattern - a pre-existing inconsistency, not created or resolved by this task (see section 5). |

## 2. CONFIRMED business rules

| # | Rule | Implementation |
|---|---|---|
| E1 | Minimum 15 days per in-service EL encashment request | `LeaveEncashmentService.IN_SERVICE_MINIMUM_DAYS`, pre-existing. |
| E2 | Balance source = the authoritative available EL ledger balance at application time (unified statutory pool when `UNIFIED_ACTIVE`, else the legacy `encashable_available` balance) - never a cached/reconstructed figure | Pre-existing (`resolveElBalance`, `StatutoryLeaveLedgerService`). |
| E3 | Maximum 50% of that same authoritative available balance, exact fraction, **no rounding** | **New** (this task): `LeaveEncashmentService.MAXIMUM_ENCASHMENT_FRACTION` (0.50), `enforceMaximumEncashment()`, checked against the balance read at application time, in the same place and same authoritative source as E2 - sufficiency (E2) is checked before the cap (E3), so a genuinely insufficient balance still surfaces as `InsufficientLeaveBalanceException`, never masked by the cap. A consequence: a balance below 30 days can never satisfy both E1 and E3 together (e.g. EL=20 -> cap 10 -> NOT ELIGIBLE at any request size). |
| E4 | One sanctioned encashment per calendar year, consumed at HR sanction, not payment | Pre-existing (`enforceOncePerCalendarYear`, scoped to `IN_SERVICE_EL`). |
| E5/E6 | An active (not yet decided) application blocks a new one; a finally rejected application does not | Pre-existing. |
| E7/E8 | A validly withdrawn application (withdrawn while still PENDING at both gates) does not block a new application the same year; a decided (sanctioned or rejected) one cannot be withdrawn | **New** (this task): `withdrawnAt`/`withdrawalReason` columns (`V125__el_encashment_ceiling_and_withdrawal.sql`), `LeaveEncashmentService.withdraw()`, DB backstop `ck_leave_encashment_withdrawal_pre_sanction`, `PATCH /api/v1/self-service/leave/encashment/{id}/withdraw`. |
| E12/E24 | Payment-state (pending/failed) never restores annual eligibility; the 50% ceiling is evaluated once, at application time, not re-evaluated at sanction | Consistent with the pre-existing pattern of freezing the pay snapshot at `apply()` time (`applyEmolumentsSnapshot`) - the CONFIRMED-by-user default for this task; not re-derived at `hrApprove()`/`financeApprove()`. |

## 3. Payment flow (unchanged by this task)

```
EMPLOYEE -> apply() [E1,E2,E3,E4,E5/E6/E7/E8] -> HR Gate 1 -> Finance Gate 2 (debit + Service Book)
  -> SupplementaryDisbursementService.isPayrollActive()? -> PAYROLL : SUPPLEMENTARY DISBURSEMENT

EXISTING SANCTIONED ENCASHMENT -> pay revision -> LeaveFinancialRevisionService.calculate()
  -> verify() -> approve() (DISBURSEMENT_PENDING) -> isPayrollActive()? -> PAYROLL : SUPPLEMENTARY
  -> DISBURSED
```

## 4. What this task actually added

Architecture mapping (see PR/commit history) found that nearly everything in the brief already
existed. Only two gaps were real, both additive:

1. **E3 (50% maximum cap)** - was completely absent before this task (no code, no test, no UI).
2. **E7/E8 (withdrawal)** - no `WITHDRAWN` concept existed; an application could only ever end as
   sanctioned or rejected.

Both landed as additive changes on top of the existing `LeaveEncashmentApplication`/`LeaveEncashmentService`
(new migration `V125`, no edits to V1-V124). No new engine, no new controller for the arrear side
(`LeaveFinancialRevisionService` already covered it), no RBAC migration of the existing legacy-role
endpoints (deliberately out of scope - see section 5).

## 5. Deliberately deferred / flagged, not resolved by this task

* **RBAC inconsistency** (`hasRole('HR_ADMIN'/'FINANCE_ADMIN')` vs the seeded but unused
  `HR_MAKER_BILL`/`HR_ADMIN_BILL`/`FIN_MAKER_DISB`/`FIN_ADMIN_DISB` DB-backed permissions) - flagged
  to the user during scoping; user chose not to migrate the existing, already-tested encashment/revision
  endpoints as part of this task (minimum-necessary-change). Worth a dedicated pass before a
  staging/prod rollout that depends on the granular maker-checker role names specifically.
* **Sanctioned-encashment reversal and annual eligibility** - `reverseApproved()` does not restore
  the consumed annual opportunity; this was pre-existing behaviour, not re-examined here
  (`SANCTIONED_ENCASHMENT_REVERSAL_ANNUAL_ELIGIBILITY` remains an open question if it ever needs to
  change).
* Everything under "Existing deferrals to preserve" in the task brief (`LEAVE_BASELINE_DUAL_SSOT`,
  `REGION` scope, real-device Attendance UAT, face verification, `HALF_PAY` monetary rule, LND
  Payroll recovery, dies-non marker, historical HR reconciliation) - untouched.
