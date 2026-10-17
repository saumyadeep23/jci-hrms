# POST R6 Compliance Hardening — BRD Traceability Matrix

**Migration:** V158 (NOT YET applied to operational `jcihrms`)  
**Depends on:** V157 (R&P Rules Foundation, also not yet applied)  
**Status:** Approved for combined V157+V158 release as of 2026-10-02; not yet applied to operational `jcihrms`.

---

## Five Compliance Controls (Release 6)

### Control 1 — Explicit Feeder-Grade to Target-Grade Rule

| Attribute | Detail |
|---|---|
| **Requirement** | The `preview()` endpoint must validate that the employee's substantive feeder grade scale (`feederScaleId`) is explicitly listed in the matching rule's feeder-scale set. A rule that covers the feeder *group* but not the specific feeder *grade* must be treated as a mismatch. |
| **Gap before V158** | `preview()` checked `targetScaleId` against `rule.getTargetScales()` but never checked `feederScaleId` against `rule.getFeederScales()`. An employee at grade E0A could incorrectly pass preview via a rule that only covered grade E0. |
| **Implementation** | `RpRuleSetService.preview()`: feeder-scale check inserted *before* the existing target-scale check (lines ~456–476). Returns a populated `rejectionReasons` entry naming the mismatched feeder scale and listing the rule's permitted feeder scales. |
| **Schema change** | None. |
| **Tests** | `RpRuleSetHardeningIT`: `preview_withFeederScaleNotInRule_rejectsFeederScale`, `preview_withMatchingFeederAndTargetScales_permits` |

---

### Control 2 — Approved-Rule-Only Overlap Evaluation

| Attribute | Detail |
|---|---|
| **Requirement** | Requests with status SUBMITTED, RETURNED, or REJECTED must never block a new `CREATE_RULE` submission for a non-overlapping date range or a different path. Only ACTIVE (approved) rules participate in the `EXCLUDE` overlap constraint. |
| **Gap before V158** | Conceptually sound but not explicitly tested. The `EXCLUDE USING gist` constraint in V157 already filters `WHERE (status = 'ACTIVE' AND deleted_at IS NULL)`, so pending requests were never in the EXCLUDE path. The gap was in test coverage and documentation, not in the schema. |
| **Implementation** | `RpRuleSetService`: no code change required (EXCLUDE was already ACTIVE-only). Added explicit test to verify a pending AMEND request does not prevent a new CREATE for a non-overlapping date range. |
| **Schema change** | None (EXCLUDE constraint already correct in V157). |
| **Tests** | `RpRuleSetHardeningIT`: `pendingAmendRequest_doesNotBlockNewCreateForDifferentDateRange` |

---

### Control 3 — True Effective-Dated Amendment Versioning

| Attribute | Detail |
|---|---|
| **Requirement** | Approving an AMEND_RULE request must (a) create a new `RpPromotionRuleSet` entity starting at `proposedEffectiveFrom`, (b) close the old version by setting its `effective_to = proposedEffectiveFrom - 1 day`, and (c) record a `predecessor_id` FK on the new version pointing to the old version. `proposedEffectiveFrom` is mandatory for AMEND_RULE and must be strictly after the existing rule's `effective_from`. |
| **Gap before V158** | `applyAmend()` mutated the existing rule in-place (updated title, effectiveTo, feeder/target scales on the same row). This destroyed the historical record for as-of-date queries and made the audit trail unreliable. |
| **Implementation** | `RpRuleSetService.populateAmendFields()`: added null-check for `proposedEffectiveFrom` (throws `MasterDataValidationException`) and strictAfter check at the top. `applyAmend()`: complete rewrite — closes old version via `saveAndFlush()` (to flush before INSERT), creates new `RpPromotionRuleSet` with `predecessorId = old.getId()`. |
| **Schema change** | V158 adds `predecessor_id BIGINT REFERENCES post_rp_promotion_rule_sets(id)` + partial index `ix_rp_rule_predecessor`. |
| **Tests** | `RpRuleSetHardeningIT`: `amendRule_createsNewVersion_withPredecessorLink`, `amendRule_preservesOldVersionForAsOfDate`, `amendRule_requiresProposedEffectiveFrom`, `amendRule_requiresEffectiveFromStrictlyAfterOriginal` |
| **Breaking change** | `RpRuleSetIT.duplicateSubmission_forSameRuleSet_isRejected` updated to pass `LocalDate.of(2026, 6, 1)` as `proposedEffectiveFrom` in both AMEND_RULE DTOs. |

---

### Control 4 — Cross-Cadre Hard Block

| Attribute | Detail |
|---|---|
| **Requirement** | A promotion rule set whose feeder group and target group belong to different cadres (e.g. EXECUTIVE feeder → STAFF target) must be rejected at both submit time and approval time. |
| **Gap before V158** | The `cadre` field on `RpPromotionRuleSet` was informational only. No validation prevented a CREATE_RULE request whose feeder group was EXECUTIVE-cadre and whose target group was STAFF-cadre. |
| **Implementation** | `RpRuleSetService`: new private method `validateSameCadre(feederGroup, targetGroup)`. Called in `populateCreateFields()` (submit), `populateAmendFields()` (submit, when group is changed), `applyCreate()` (approval, as defence), and `applyAmend()` (approval, as defence). |
| **Schema change** | None. |
| **Tests** | `RpRuleSetHardeningIT`: `createRule_withDifferentCadreGroups_isRejectedAtSubmit`, `createRule_withSameCadreGroups_isAccepted` |

---

### Control 5 — DPC Scope as Organisational Scope Only

| Attribute | Detail |
|---|---|
| **Requirement** | The `dpc_id` (and `department_id`, `ro_id`) on `RpPromotionRuleSet` are organisational scope qualifiers only. They identify which organisational unit's promotion policy applies. No DPC committee composition, DPC meeting workflow, minutes, or sealed-cover creation/custody is implemented in Release 6. |
| **Gap before V158** | DPC-scoped rules existed in the schema but had no integration tests verifying their lifecycle (create → approve → preview → overlap prevention → effective-date boundary). |
| **Implementation** | V157's exclusion identity and `RpRuleSetService.preview()` use the full exact scope tuple `(feeder, target, department, RO, DPC)`. A null scope is organisation-wide only, never a wildcard. |
| **Schema change** | V157 uses NULL-safe `COALESCE(scope_id, 0)` keys in the GIST exclusion constraint. |
| **Tests** | `RpRuleSetHardeningIT`: `deptScoped_approvedRule_appearsInPreview_forThoseGroups`, `deptScoped_overlap_isPreventedByExcludeConstraint`, `samePath_inDifferentDepartmentScopes_mayBeApprovedAndPreviewedIndependently`, `deptScoped_rule_respectsEffectiveDateBoundary` |
| **Explicit out-of-scope** | DPC committee composition, DPC meeting scheduling/workflow, DPC minutes, sealed-cover creation/custody/encryption/opening — none of these are implemented in Release 6 (or V158). |

---

## Schema Changes (V158)

```sql
ALTER TABLE post_rp_promotion_rule_sets
    ADD COLUMN IF NOT EXISTS predecessor_id BIGINT
        REFERENCES post_rp_promotion_rule_sets (id);

CREATE INDEX IF NOT EXISTS ix_rp_rule_predecessor
    ON post_rp_promotion_rule_sets (predecessor_id)
    WHERE predecessor_id IS NOT NULL;
```

Additive only. No existing column modified. No existing trigger, constraint, or index changed. Safe to roll back by dropping the column and index if needed, but only before any amendments are recorded.

---

## DTO / API Changes

| Element | Change |
|---|---|
| `RpRuleSetResponse` (Java record) | Added `Long predecessorId` field (after `version`) |
| `RpRuleSetResponse` (TypeScript interface) | Added `predecessorId: number \| null` (after `version`) |
| `RpRuleSetService.preview()` response | `rejectionReasons` may now contain a feeder-scale mismatch message (Control 1) |

The REST API shape is backward-compatible: existing `RpRuleSetResponse` consumers that do not read `predecessorId` continue to function unchanged.

---

## Test Results

| Class | Tests | Pass | Fail |
|---|---|---|---|
| `RpRuleSetIT` | 18 | 18 | 0 |
| `RpRuleSetHardeningIT` | 13 | 13 | 0 |
| `RpRulesPage.test.tsx` | 16 | 16 | 0 |
| **Latest focused verification total** | **47** | **47** | **0** |

---

## Deployment Checklist

**Before applying V158 to operational `jcihrms`:**

1. Apply V157 first (pre-requisite). Confirm `SELECT MAX(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+$'` returns 157.
2. Back up `jcihrms` (pg_dump with timestamp).
3. Apply V158: `flyway migrate -target=158`
4. Verify max version returns 158.
5. Restart ECS service and confirm `/actuator/health` returns UP.
6. Run `SchemaValidationProfileIT` (profile: schema-validation) against the operational DB to confirm Hibernate mapping.

**V157 + V158 are both additive. Rolling back V158 alone: `ALTER TABLE post_rp_promotion_rule_sets DROP COLUMN IF EXISTS predecessor_id;` plus `DROP INDEX IF EXISTS ix_rp_rule_predecessor;` — safe only if no amendments have been approved.**

---

## Outstanding Decisions / Blockers

1. **Amendment version chain display** — The `RpRulesPage` frontend currently does not render `predecessorId` or a version history panel. A follow-on task should add a "View amendment history" link.
2. **Amended rule code collision** — `generateAmendedRuleCode()` appends `-A<seq>` to the original code. If the base code is already 30 characters, it truncates. A `proposedRuleSetCode` override in the AMEND_RULE request avoids this — but the frontend does not expose that field yet.
3. **V157+V158 combined release** — Both migrations are unreleased. The operational release approval must cover both together; they cannot be applied independently (V158 requires the V157 tables).
