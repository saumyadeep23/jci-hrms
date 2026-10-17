# POST R6: R&P Rules Foundation

**Status:** Built 2026-10-02. V157 NOT YET applied to operational `jcihrms`.  
**Migration:** `V157__post_rp_rules_foundation.sql`  
**Scope:** Promotion path configuration (feeder → target sanctioned group). No promotion transactions, no incumbency/payroll/leave/APAR changes.

---

## Domain Model

### Core Concept

A **Promotion Rule Set** defines that employees in a *feeder* sanctioned scale group are eligible for promotion to a *target* sanctioned scale group, subject to specific grade-scale and date constraints. This is **configuration only** — the rule governs which paths are permitted; eligibility screening and individual selection are not automated by this release.

### Entities

| Table | Purpose |
|---|---|
| `post_rp_promotion_rule_sets` | Approved, effective-dated promotion rules (immutable once approved) |
| `post_rp_rule_set_feeder_scales` | ManyToMany: approved rule → feeder grade scales |
| `post_rp_rule_set_target_scales` | ManyToMany: approved rule → target grade scales |
| `post_rp_rule_set_requests` | Maker-checker governance requests |
| `post_rp_rule_set_req_feeder_scales` | Proposed feeder scales for a request |
| `post_rp_rule_set_req_target_scales` | Proposed target scales for a request |
| `post_rp_audit_event` | Append-only audit log for all R&P rule lifecycle events |

### Key Enums

- `RpPromotionMode`: `IN_SITU` (same-group in-place upgrade), `CROSS_GROUP` (feeder → different target group)
- `RpRuleSetStatus`: `ACTIVE`, `INACTIVE`
- `RpRuleSetRequestType`: `CREATE_RULE`, `AMEND_RULE`, `ACTIVATE_RULE`, `DEACTIVATE_RULE`
- `RpRuleSetRequestStatus`: `SUBMITTED`, `APPROVED`, `REJECTED`, `WITHDRAWN`, `RETURNED`

---

## Business Rules

1. **One-step promotion only.** For each feeder grade scale at hierarchy level H, the target rule must only include scales at level H+1. If the target sanctioned group contains a scale at H+1, no scale higher than H+1 is permitted in the target rule (E0→E2 skip rejected when E1 exists in the target group).

2. **IN_SITU requires same group.** A rule with `promotionMode = IN_SITU` must have `feeder_group_id = target_group_id`. Enforced by DB CHECK constraint `ck_rp_insitu_same_group`.

3. **No overlap.** Two ACTIVE rules for the same (feeder_group, target_group) pair cannot overlap in effective date range. Enforced by `EXCLUDE USING gist` with `btree_gist` extension.

4. **Self-approval blocked.** The maker (submitter) cannot approve their own request.

5. **One active request per target rule.** A rule set cannot have more than one open (SUBMITTED) request at a time. Enforced by partial unique index `uq_rp_req_one_active_per_target`.

6. **No PostMaster foreign key.** Rule sets relate to sanctioned scale *groups*, not to specific post seats (PostMaster). The sanctioned group is the capacity pool.

7. **Configuration only.** No promotion transaction, incumbency row, payroll record, leave ledger entry, or APAR record is created or modified by any endpoint in this release.

---

## RBAC

| Permission | Role | What it allows |
|---|---|---|
| `POST_RP_VIEW` | HR_ADMIN_PERS, HR_ADMIN, AUDITOR, DIRECTOR, CMD | Read rule register, requests, preview |
| `POST_RP_SUBMIT` | HR_ADMIN_PERS | Submit new CREATE_RULE / AMEND / ACTIVATE / DEACTIVATE requests; resubmit RETURNED; withdraw SUBMITTED |
| `POST_RP_APPROVE` | HR_ADMIN | Approve, reject, return SUBMITTED requests |

Organisation-wide scope (no department/RO/DPC filtering on the R&P data itself).

---

## API Summary

Base path: `/api/v1/post-management/rp-rules`

| Method | Path | Permission | Description |
|---|---|---|---|
| GET | `/rule-sets` | POST_RP_VIEW | Paginated approved rule register; filter by `status` |
| GET | `/rule-sets/{id}` | POST_RP_VIEW | Single approved rule |
| GET | `/requests` | POST_RP_VIEW | Paginated requests; filter by status/type/submittedBy |
| GET | `/requests/{id}` | POST_RP_VIEW | Single request |
| POST | `/requests` | POST_RP_SUBMIT | Submit a new request |
| POST | `/requests/{id}/approve` | POST_RP_APPROVE | Approve (checker) |
| POST | `/requests/{id}/reject` | POST_RP_APPROVE | Reject (checker, remarks required) |
| POST | `/requests/{id}/return` | POST_RP_APPROVE | Return to maker (checker, remarks required) |
| POST | `/requests/{id}/resubmit` | POST_RP_SUBMIT | Resubmit RETURNED (maker) |
| POST | `/requests/{id}/withdraw` | POST_RP_SUBMIT | Withdraw SUBMITTED (maker) |
| GET | `/preview` | POST_RP_VIEW | Read-only promotion-path diagnostic (no side effects) |

### Preview response fields

- `pathExists` — whether an approved, currently-effective rule covers the (feederGroupId, targetGroupId) pair
- `ruleSetCode`, `ruleSetTitle`, `ruleEffectiveFrom`, `ruleEffectiveTo` — the matching rule, if any
- `promotionMode` — `IN_SITU` or `CROSS_GROUP`
- `targetScalePermitted` — whether the requested `targetScaleId` (if provided) is in the rule's target scales
- `targetGroupSanctionedCount`, `targetGroupSeatsActive`, `targetGroupSeatsVacant` — current capacity snapshot
- `rejectionReasons` — human-readable reasons if path does not exist or scale is not permitted

---

## Test Matrix

| Test | Class |
|---|---|
| Maker submits → checker approves → rule is ACTIVE | `RpRuleSetIT` |
| Self-approval rejected | `RpRuleSetIT` |
| Return-and-resubmit lifecycle | `RpRuleSetIT` |
| Return without remarks rejected | `RpRuleSetIT` |
| Maker withdraws SUBMITTED | `RpRuleSetIT` |
| Duplicate submission rejected | `RpRuleSetIT` |
| IN_SITU rule requires feeder=target group | `RpRuleSetIT` |
| IN_SITU with different groups rejected | `RpRuleSetIT` |
| E0→E1 cross-group accepted | `RpRuleSetIT` |
| E0→E2 skip rejected when target group has E1 | `RpRuleSetIT` |
| E0→E1 in clubbed group accepted | `RpRuleSetIT` |
| Preview with approved rule | `RpRuleSetIT` |
| Preview with no rule | `RpRuleSetIT` |
| Preview with expired rule | `RpRuleSetIT` |
| Preview with disallowed target scale | `RpRuleSetIT` |
| Preview shows capacity | `RpRuleSetIT` |
| Submitted request appears in search | `RpRuleSetIT` |
| Approve does NOT create incumbency or leave entry | `RpRuleSetIT` |
| Hibernate entity mapping at V157 | `SchemaValidationProfileIT` |
| Frontend: rule register empty state | `RpRulesPage.test.tsx` |
| Frontend: rule code/title rendering | `RpRulesPage.test.tsx` |
| Frontend: scale badges | `RpRulesPage.test.tsx` |
| Frontend: one-step notice | `RpRulesPage.test.tsx` |
| Frontend: checker buttons (approve/reject/return) | `RpRulesPage.test.tsx` |
| Frontend: approve calls /approve endpoint | `RpRulesPage.test.tsx` |
| Frontend: resubmit for RETURNED request | `RpRulesPage.test.tsx` |
| Frontend: RETURNED badge + remarks | `RpRulesPage.test.tsx` |
| Frontend: preview tab inputs | `RpRulesPage.test.tsx` |
| Frontend: preview shows Path Exists | `RpRulesPage.test.tsx` |
| Frontend: preview shows No Approved Path | `RpRulesPage.test.tsx` |

---

## Unresolved Business Decisions

1. **Clubbed IN_SITU groups** — When two grade scales (e.g. E0/E0A) are both in the same group and an IN_SITU promotion is defined, the one-step check uses `targetGroup.getGradeScales()`. If there are multiple levels within the same group, the validation may be more permissive. Confirm the intended semantics with the policy owner before configuring an IN_SITU rule for a multi-level group.

2. **Overlap enforcement scope** — The EXCLUDE constraint covers `(feeder_group_id, target_group_id, date_range)` for ACTIVE rules only. An INACTIVE rule can overlap. Whether an ACTIVATE request should check for overlap against existing ACTIVE rules (not just ACTIVE ones) needs business confirmation.

3. **AMEND_RULE behaviour** — The current implementation creates a new AMEND_RULE request but does not yet enforce whether the proposed change preserves the one-step rule relative to the existing approved rule. The validation runs on the proposed scales, not on the diff.

4. **Cross-cadre rules** — The cadre field on the rule set is informational only; no constraint prevents a BOARD-cadre rule from referencing EXECUTIVE-cadre grade scales. Confirm whether cross-cadre rule sets should be blocked.

5. **DPC scope** — The rule set has nullable `dpc` (departmental purchase centre) association, but no tests cover DPC-scoped rules. Confirm whether DPC-scoped R&P rules are required or whether department/RO scope is sufficient.

---

## Deployment Checklist

**Before applying V157 to operational `jcihrms`:**

1. Back up `jcihrms` (pg_dump with timestamp).
2. Verify `btree_gist` extension is enabled on operational DB (`SELECT * FROM pg_extension WHERE extname = 'btree_gist'`).
3. Confirm V156 is the current head: `SELECT MAX(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+$'`.
4. Apply migration: `flyway migrate -target=157` (do not use `baseline` or `repair`).
5. Verify: `SELECT MAX(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+$'` returns `157`.
6. Restart ECS service and confirm `/actuator/health` returns UP.
7. Run `SchemaValidationProfileIT` against operational DB (profile: schema-validation) to confirm Hibernate mapping.
8. Assign `POST_RP_VIEW`, `POST_RP_SUBMIT`, `POST_RP_APPROVE` permissions to appropriate roles via the existing `role_permissions` grants (already seeded by V157 — no manual inserts required).

**V157 is additive (new tables and permissions only). No existing table or column is modified. Safe to roll back by dropping the new tables if needed, but only before any R&P data is entered.**
