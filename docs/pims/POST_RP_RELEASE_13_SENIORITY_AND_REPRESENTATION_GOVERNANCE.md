# Release 13: R&P Seniority and Representation Governance

## Status: CLOSED — 2026-10-04

### Gate Results (all passed)
| Gate | Test class | Result |
|------|-----------|--------|
| Gate 1 — Flyway Bootstrap + Hibernate Validation | SchemaValidationProfileIT | ✓ 5/5 |
| Gate 2 — Ranking and Policy Enforcement | SeniorityGovernanceIntegrationTest | ✓ 17/17 |
| Gate 3 — Complete Workflow Lifecycle | SeniorityGovernanceIntegrationTest | ✓ (included above) |
| Gate 4 — Security and RBAC | SeniorityGovernanceSecurityTest | ✓ 13/13 |
| Gate 5 — Real Adapter + Release 8 Regression | RpSeniorityAdapterIntegrationTest | ✓ 11/11 |
| Gate 6 — Frontend Component | SeniorityRegisterPage.test.tsx | ✓ 9/9 |

Total: 50 backend tests pass, 9 frontend tests pass.

**V164 NOT YET applied to operational jcihrms — apply with backup, migration, verify before next release.**
**Next migration slot: V165.**

## Contract

### Frozen Business Rules

1. **Seniority arises from regular appointment to the concerned cadre/grade only.**
   - Direct recruitment: regular appointment/joining with approved selection order.
   - Promotion: regular appointment/promotion with approved offline DPC/select-list order.
   - Ad-hoc/officiating service alone confers no regular seniority.
   - Preserve authoritative dates and source order references.

2. **Ordering is evidence-backed and authority-governed.**
   - Same recruitment batch: approved selection order.
   - Same promotion selection: approved select-list order.
   - Seniority-cum-fitness: feeder seniority where prescribed.
   - Direct recruit/promotee quota rotation only under an explicit approved governing rule, against available appointees.
   - Evidence-backed competent-authority orders may override normal ordering.
   - Never invent precedence, quota rules or DOB/employee-number tie-breaks.
   - Missing or unresolved ordering blocks finalization with explicit diagnostics.
   - If existing R&P metadata cannot represent a required policy, provide structured governed configuration; no arbitrary expressions or hard-coded policy defaults.

3. **Registers are organisation-wide for each approved distinct seniority unit/cadre/grade/post.**
   - Department, RO, location or DPC alone cannot split a register.
   - Separate units require an explicit approved governing rule/order (separation_rule_reference).

4. **Representation period is a configured policy parameter.**
   - No invented default. Provisional publication requires a valid configured period.
   - Extension/reopening requires designated competent-authority permission, recorded reason/order and immutable audit.
   - Authority designation must be configured before extension actions work.
   - Final-published corrections produce successor versions; never rewrite published versions.

5. **Strict DB-backed role separation.**
   - HR_MAKER_PERS: prepares draft entries.
   - HR_ADMIN_PERS: reviews/publishes provisional, decides representations and publishes final.
   - HR_ADMIN: approves/finalizes only.
   - Maker and final approver must differ.
   - HR_ADMIN_PERS cannot finally approve.
   - Final publication changes publication status only, never approved contents.
   - Unresolved representations block final approval.

---

## Migration

- V164: `V164__seniority_register_governance.sql`
- Tables: seniority_registers, seniority_register_versions, seniority_draft_entries, seniority_version_entries, seniority_representations, seniority_register_audit, seniority_register_extensions
- Permissions: SENIORITY_VIEW, SENIORITY_PREPARE, SENIORITY_PUBLISH_PROVISIONAL, SENIORITY_DECIDE_REPRESENTATION, SENIORITY_FINAL_APPROVE, SENIORITY_EXTEND

---

## Adapter

`SeniorityRegisterAdapterImpl` (replaces `UnavailableRpSenioritySnapshotVerifier` for `!test` profile):
- `isAuthoritative(versionId)`: true if a FINAL_PUBLISHED version with that UUID exists.
- `getActiveCandidates(versionId, cutOffDate)`: entries from that version where `regular_appointment_date ≤ cutOffDate`, ordered by `seniority_rank`.
- Fail-closed for missing, PROVISIONAL, or SUPERSEDED versions.

---

## Six Acceptance Gates

### Gate 1 — Flyway Bootstrap + Hibernate Validation
- SchemaValidationProfileIT: `prepareDisposableDatabaseAtExactly163` → updated to target V164.
- `startsAsANonWebContext_withoutBootstrapRunnersOrScheduling_pinnedToFlyway164_andWritesNothing`
- `theProfileNeverMigrates_theHistoryIsLeftExactlyAsFound` asserts max version = 164.
- All Hibernate entity mappings pass validate against the V164 schema.

### Gate 2 — Ranking and Policy Enforcement
Tests in `SeniorityGovernanceIntegrationTest`:
- `directRecruitment_rankedBySelectionOrder`: two DR employees, different selection orders → lower order ranks first.
- `promotion_rankedBySelectListOrder`: two promoted employees → select-list order respected.
- `adhocService_excluded_noSeniorityRank`: employee with only adhoc service → marked EXCLUDED in draft.
- `organisationWide_noUnitSplit_withoutRule`: two units with same cadre but no separation_rule → same register, both included.
- `separateUnit_requiredRule_blocksWithoutConfig`: attempt to publish separate units without approved rule → blocked with diagnostic.
- `unresolvedOrdering_blocksFinalisation`: entry missing selection_order_reference → UNRESOLVED_ORDERING diagnostic, final approval denied.
- `configuredQuotaRule_appliedOnlyWhenExplicit`: quota rotation absent without configured rule.

### Gate 3 — Complete Workflow Lifecycle
Tests in `SeniorityGovernanceIntegrationTest`:
- `draftToProvisional_snapshotIsImmutable`: publish provisional → `seniority_version_entries` rows unchanged after subsequent draft edits.
- `representationPeriod_configuredDeadline_required`: provisional publication without configured period → 422.
- `representation_submittedAndDecided_correctionApplied`: employee submits representation → HR_ADMIN_PERS decides accepted → correction reflected in final version.
- `representation_rejected_noChangeInFinalVersion`: rejected representation → final version unchanged.
- `unresolvedRepresentations_blockFinalApproval`: SUBMITTED representation → final approval → 422.
- `extension_authorized_extendsDeadline`: HR_ADMIN_PERS with configured authority extends representation period → new deadline persisted, audit recorded.
- `extension_unauthorizedRole_forbidden`: HR_MAKER_PERS attempts extension → 403.
- `successorRevision_finalPublishedCorrection_createsNewVersion`: correct FINAL_PUBLISHED → new version created, old immutable.
- `invalidTransition_draftToFinal_rejected`: skip provisional → 422.

### Gate 4 — Security and RBAC
Tests in `SeniorityGovernanceSecurityTest`:
- `unauthenticated_allEndpoints_unauthorized`.
- `wrongPermission_makerCannotPublishProvisional`: HR_MAKER_PERS on publish provisional → 403.
- `wrongPermission_makerCannotFinalApprove`: HR_MAKER_PERS on final approve → 403.
- `wrongPermission_adminCannotPrepare`: HR_ADMIN on prepare/edit → 403.
- `adminPersSelfApproval_finalApprove_denied`: same actor who submitted draft attempts HR_ADMIN final approve → 422.
- `hrAdminPers_cannotFinalApprove`: actor with only HR_ADMIN_PERS cannot call final-approve endpoint → 403.
- `jwtClaimAlone_withoutDbRole_forbidden`: JWT with ROLE_ADMIN but no DB role assignment → 403.
- `ownEntry_employeeCanSubmitRepresentationOnSelf`: employee with no HR role submits representation on own entry → 200.
- `ownEntry_employeeCannotSubmitRepresentationForOther`: employee submits for another employee's entry → 403.
- `auditTimeline_hasActionActorRoleTimestamp`: audit entries include actor_role.

### Gate 5 — Real Adapter and Release 8 Regression
Tests in `RpSeniorityAdapterIntegrationTest`:
- `finalPublishedVersion_isAuthoritative`: `isAuthoritative(finalVersionId)` = true.
- `provisionalVersion_notAuthoritative`: `isAuthoritative(provisionalVersionId)` = false.
- `unknownVersion_notAuthoritative`: random UUID → false.
- `getActiveCandidates_respectsCutOffDate`: entries with date > cutOff → excluded.
- `getActiveCandidates_orderedByRank`: entries returned in seniority_rank order.
- `supersededVersion_notAuthoritative`: superseded version → false.
- **Release 8 regression** (via `RpCaseWorkflowIntegrationTest` - existing): existing frozen cases retain their referenced immutable version and snapshots unchanged. New case with real final-published versionId resolves correctly. Case with only provisional versionId is rejected (fail-closed).

### Gate 6 — Frontend
Tests in `SeniorityRegisterPage.test.tsx`:
- `renders_registerList_forViewer`: SENIORITY_VIEW permission → register list shown.
- `hidesRegisterList_withoutViewPermission`: no permission → redirect/403 shown.
- `prepareTab_showsDraftEntries_forMaker`: SENIORITY_PREPARE → draft entries editable.
- `publishProvisionalButton_visibleOnlyForAdminPers`: SENIORITY_PUBLISH_PROVISIONAL → button visible.
- `finalApproveButton_visibleOnlyForAdmin`: SENIORITY_FINAL_APPROVE → button visible.
- `diagnosticsPanel_showsUnresolvedOrderingWarnings`.

---

## Scenario-to-Test Mapping

| Business Requirement | Test | Gate |
|---|---|---|
| DR ranked by selection order | directRecruitment_rankedBySelectionOrder | 2 |
| Promotion by select-list order | promotion_rankedBySelectListOrder | 2 |
| Ad-hoc excluded | adhocService_excluded_noSeniorityRank | 2 |
| Org-wide, no split without rule | organisationWide_noUnitSplit_withoutRule | 2 |
| Separate unit requires explicit rule | separateUnit_requiredRule_blocksWithoutConfig | 2 |
| Unresolved ordering blocks finalization | unresolvedOrdering_blocksFinalisation | 2 |
| Draft → Provisional snapshot immutability | draftToProvisional_snapshotIsImmutable | 3 |
| Representation period required for provisional | representationPeriod_configuredDeadline_required | 3 |
| Representation decided, correction in final | representation_submittedAndDecided_correctionApplied | 3 |
| Unresolved representations block final approval | unresolvedRepresentations_blockFinalApproval | 3 |
| Extension with configured authority | extension_authorized_extendsDeadline | 3 |
| Successor revision from FINAL_PUBLISHED | successorRevision_finalPublishedCorrection_createsNewVersion | 3 |
| Maker cannot publish provisional | wrongPermission_makerCannotPublishProvisional | 4 |
| HR_ADMIN_PERS cannot finally approve | hrAdminPers_cannotFinalApprove | 4 |
| Self-approval denied | adminPersSelfApproval_finalApprove_denied | 4 |
| JWT bypass denied | jwtClaimAlone_withoutDbRole_forbidden | 4 |
| Final version isAuthoritative | finalPublishedVersion_isAuthoritative | 5 |
| Provisional not authoritative | provisionalVersion_notAuthoritative | 5 |
| Cut-off date respected | getActiveCandidates_respectsCutOffDate | 5 |
| Release 8 frozen cases unchanged | RpCaseWorkflowIntegrationTest regression | 5 |
| Frontend permission guards | render/permission tests | 6 |

---

## Non-Goals (Explicit Exclusions)

- DPC composition, sealed-cover matters, automatic promotion.
- Employee/post movement, payroll changes.
- Rewriting frozen case history.
- Quota rotation without explicit approved governing rule.
- DOB/employee-number tie-breaks (explicitly prohibited).
