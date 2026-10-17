# Leave Policy - Controlled Rules & Configuration Administration (Gate B)

Migration: `V123__leave_policy_governance.sql` (forward-only; B117 and V1-V122 untouched).
UI: `/admin/leave/policy-governance` (permission `LEAVE_POLICY_VIEW`). API: `/api/leave-policy-governance`.

## What it is - and is not

HR may change a **bounded set of numeric parameters** of the V118 rule table (`leave_category_rules`) through a maker-checker process. It is not a generic "edit every constant" screen:
no formulas, no expressions, no free-form JSON, no toggles for protected controls. The set of editable parameters is a closed, code-owned catalogue
(`LeavePolicyGovernanceCatalog`); HR cannot add to it.

## Lifecycle (reuses the V118 vocabulary)

| Stage | Where it lives |
|---|---|
| PROPOSED | `leave_policy_change_proposals` (maker; never visible to the resolver) |
| APPROVED / FUTURE_EFFECTIVE | a NEW `leave_category_rules` row: `status = ACTIVE`, `effective_from` in the future |
| ACTIVE | the same row once its `effective_from` is reached (resolved by date, no job, no clock dependency) |
| RETIRED | `status = RETIRED` or its `effective_to` passed |
| REJECTED | proposal only; the rule table is never touched |

On approval the previous head version is closed (`effective_to = new effective_from - 1`) and its evidence requirements are copied to the new version. A rule version's values, and
its evidence requirements, are immutable by database trigger (only ACTIVE -> RETIRED and a one-time `effective_to` may move). Proposals are one-way; the audit table is append-only.

## One resolver

`LeavePolicyRepository.effectiveRules` (ACTIVE, `effective_from <= date <= effective_to`, newest version first) remains the only resolution path; `LeavePolicyService.selectRule`
applies the employment category. Gate B "current" views call `resolveForCategory`, which is the same query. Every leave application keeps `policy_rule_id` / `policy_snapshot` of the
version it was created under, so a later approval never recalculates history.

## Authorization

| Permission | Roles | Meaning |
|---|---|---|
| `LEAVE_POLICY_VIEW` | HR_MAKER_PERS, HR_ADMIN_PERS | read settings, history, proposals, audit, classification |
| `LEAVE_POLICY_PROPOSE` | HR_MAKER_PERS | preview and propose |
| `LEAVE_POLICY_APPROVE` | HR_ADMIN_PERS | approve / reject (never the proposer) |

SYSTEM_ADMIN / SUPER_ADMIN hold none. Policy is organisation-wide, so the permission must be held at **ALL_JCI** scope (`RbacSecurity.hasPermissionAllJci`); OFFICE, HO, SELF and the inert
REGION scope never qualify. Maker != checker is enforced in the service and by a database CHECK.

## Classification (GET `/catalog`)

* **GOVERNED_CONFIGURATION / CONFIGURABLE_NOW** - `MIN_SERVICE_MONTHS`, `MAX_AGE_YEARS`, `ENTITLEMENT_DAYS` (non-regular categories), `ANNUAL_LIMIT_DAYS`, `CAREER_LIMIT_DAYS`,
  `MIN_SPELL_DAYS`, `MAX_SPELL_DAYS`, `MIN_SPELL_MONTHS`, `MAX_SPELL_MONTHS`, `MAX_SPELLS_PER_YEAR`, `MAX_SPELLS_CAREER`, `MIN_ADVANCE_DAYS`. A limit that is not set on a rule cannot be introduced,
  and a set limit cannot be removed, through this process.
* **GOVERNED_CONFIGURATION / READ_ONLY_POLICY_VALUE (BUSINESS_CONFIRMATION_REQUIRED)** - CL 8 / RH 2, EL 15 / HPL 10 half-year credits, new-joinee rates, EL 300 ceiling and buffer behaviour,
  EL / HPL reduction bases, EL spell limits, event windows, eligibility flags, evidence requirements, holiday treatment, workflow flags, structured `extra_params`.
* **CODE_INVARIANT (SYSTEM CONTROL / READ ONLY)** - append-only ledger, UNKNOWN != ZERO, provenance, exactly-once posting, idempotency, maker-checker separation, RBAC / scope, migration
  immutability, accrual algorithm and rounding, rule resolution, accounting mode, ordinary EOL does not reduce HPL, no HPL accumulation ceiling, no INITIAL_JOINING_CREDIT for migrated employees.
* **MASTER_DATA** - leave types, employment categories / cadre eligibility, combination allow-list, holiday calendar, sanction-authority matrix (own governed engine).
* **DERIVED** - balances, accruals, prorated / remaining entitlement, application snapshot.
* **EXTERNAL_INTEGRATION** - Payroll (HALF_PAY, LND recovery, pay consequence), attendance device, suspension-as-dies-non marker, Service Book posting (Gate C).

## Open business confirmations

* Whether HR may vary the statutory values listed as READ_ONLY_POLICY_VALUE (and the event windows / evidence requirements) - kept read-only until confirmed.
* REGION scope: `RegionalOffice` has no region grouping (only `state`); what a REGION grant should cover is a business decision. REGION continues to fail closed everywhere.
