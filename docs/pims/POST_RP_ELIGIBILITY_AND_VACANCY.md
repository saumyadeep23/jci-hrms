# Release 7 — R&P Eligibility and Vacancy Diagnostics

## Purpose

Release 7 is a read-only diagnostic layer. It reports sanctioned capacity, occupied seats and promotion-path eligibility as of a supplied business date. It never creates a promotion, changes incumbency, payroll, leave, APAR, seniority, or reserves a vacancy.

## Eligibility rules

- The employee must have exactly one effective `SUBSTANTIVE` post incumbency.
- The post must have an effective sanctioned-group assignment and a recognised grade scale.
- An active approved R&P rule must match the feeder group, target group and the **exact** department/RO/DPC scope. Organisation-wide scope is distinct and is never a fallback for a scoped rule.
- The feeder grade must be listed in the rule, the groups must have the same cadre, and the target group must have capacity.
- Failures are returned as stable reason codes; no heuristic routing or selection is performed.

## Vacancy formula

`vacant = max(0, sanctioned count as of date - occupied active posts as of date)`.

## APIs and UI

- `GET /api/v1/post-management/rp-eligibility/vacancy`
- `GET /api/v1/post-management/rp-eligibility/employee-preview`
- `GET /api/v1/post-management/rp-eligibility/candidates`

All require `POST_RP_VIEW`. The Post Management **Eligibility & Vacancy** page is a diagnostic interface only.

## Release boundaries

No migration is required: Release 7 uses the V153–V158 schema. V157 and V158 remain unreleased and must receive separate explicit operational approval before any production migration.

## Remaining policy decisions

Qualifying-service rules, APAR benchmarks, recruitment quotas, zone-of-consideration calculations, seniority outcomes and promotion-order approval remain future governed features. DPC composition/minutes and sealed-cover processes are outside HRMS scope.
