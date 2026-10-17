# Release 12 — Workforce Planning and Controls

## Frozen contract
Release 12 is a read-only planning view over effective-dated sanctioned groups, post-group assignments, authoritative post status, substantive incumbency, persisted promotion reservations, recorded superannuation dates and Release 11 separation requests. Business dates use Asia/Kolkata. It never creates or changes posts, strength, incumbency, reservations, recruitment, separation, payroll, leave, attendance, APAR or seniority.

The shared `WorkforcePlanningService` is the sole calculation path for Post Management and PIMS. A missing sanctioned fact, unmapped active post, or conflicting substantive incumbency is returned as a diagnostic; current data is not represented as historical truth.

## Acceptance gates
1. `SchemaValidationProfileIT`: clean Flyway/Hibernate validation through V163.
2. `WorkforcePlanningIntegrationTest`: persisted group fixtures assert strength, allocated/occupied/vacant/reserved/unallocated/excess counts, effective-date and scope isolation diagnostics.
3. `WorkforcePlanningIntegrationTest`: persisted retirement and approved Release 11 separation fixtures assert boundaries, deduplication and unavailable-source diagnostics.
4. `WorkforcePlanningIntegrationTest`: snapshots prove planning reads do not mutate operational records.
5. `WorkforcePlanningSecurityTest`: persisted RBAC maker/checker exception transitions, replay and JWT-claim denial assertions.
6. `PostManagementDashboardPage.test.tsx` and `PimsDashboardPage.test.tsx`: dashboard rendering, permission/no-access, filters/deep links, forecast source, exception timeline and error states; TypeScript and production build.

## Closure — CLOSED 2026-10-04

### Test commands

```bash
# Backend (run from backend/, or add -f backend/pom.xml from repo root)
JAVA_TOOL_OPTIONS='-Djdk.net.URLClassPath.disableClassPathURLCheck=true' \
  mvn -q '-Dsurefire.useManifestOnlyJar=false' \
  '-Dtest=SchemaValidationProfileIT,WorkforcePlanningIntegrationTest,WorkforcePlanningSecurityTest' test

# Frontend
cd frontend
npx tsc --noEmit --incremental false -p tsconfig.app.json
npm run build
npx vitest run \
  src/pages/pims/PimsDashboardPage.test.tsx \
  src/pages/pims/post-management/PostManagementDashboardPage.test.tsx \
  src/pages/pims/post-management/WorkforceExceptionPanel.test.tsx
```

### Gate results

| Gate | File(s) | Tests | Result |
|------|---------|-------|--------|
| 1 — Schema V163 | `SchemaValidationProfileIT` | 5 | PASS |
| 2 — Authoritative counts, effective-date, diagnostics | `WorkforcePlanningIntegrationTest` | 17 | PASS |
| 3 — Retirement/separation forecast, deduplication | `WorkforcePlanningIntegrationTest` | (included above) | PASS |
| 4 — No-mutation snapshots | `WorkforcePlanningIntegrationTest` | (included above) | PASS |
| 5 — RBAC maker/checker/viewer HTTP, self-approval denial, JWT bypass | `WorkforcePlanningSecurityTest` | 19 | PASS |
| 6 — Dashboard, permission gating, forecast, exception panel, error states | `PostManagementDashboardPage.test.tsx`, `PimsDashboardPage.test.tsx`, `WorkforceExceptionPanel.test.tsx` | 45 | PASS |

**Backend total: 41 tests, 0 failures, 0 errors.**
**Frontend total: 45 tests, 0 failures; TypeScript clean; production build succeeded.**

### Requirement-to-test mapping

| Requirement | Test(s) |
|-------------|---------|
| Authoritative sanctioned/occupied/vacant counts | `occupiedVacantCounts_matchPostVacancyStatus`, `unallocated_whenFewerSeatsThanSanctioned` |
| Excess detection (seats and incumbents) | `excessSeats_whenAllocatedExceedsSanctioned`, `excessIncumbents_whenOccupiedExceedsSanctioned` |
| Effective-date boundary on sanctioned groups | `effectiveDateBoundary_asOfStrengthApplied_withinRange`, `effectiveDateBoundary_asOfExpiresAfterEndDate` |
| Missing effective strength emits diagnostic | `missingEffectiveStrength_diagnostic_emittedWhenNoAsOfRecord` |
| 90-day retirement forecast with evidence | `retirementForecast_withinWindow_includedWithCorrectFields`, `retirementForecast_outsideWindow_excluded` |
| Approved separation in forecast | `approvedSeparationForecast_withinWindow_included`, `nonApprovedSeparation_notIncludedInForecast` |
| Forecast deduplication (earlier event wins) | `forecastDeduplication_retirementEarlier_retirementWins`, `forecastDeduplication_separationEarlier_separationWins` |
| Forecast missing substantive seat diagnostic | `forecastMissingSubstantiveSeat_emitsDiagnostic` |
| Forecast invalid range rejects | `forecast_invalidRange_throwsIllegalArgument` |
| No mutation of operational records | `persistedGroupFixtures_areReadWithoutMutatingOperationalRecords`, `snapshotProvesMultiplePlanningReadsDoNotMutateOperationalRecords` |
| Unauthenticated requests denied (401) | `unauthenticatedPlanningReadIsDenied`, `unauthenticatedForecastIsDenied`, `unauthenticatedExceptionCreateIsDenied` |
| Wrong-permission requests denied (403) | `noPermission_forbiddenOnPlanningRead`, `noPermission_forbiddenOnForecast`, `noPermission_forbiddenOnExceptionCreate`, `submitPermissionOnly_forbiddenOnApprove`, `approvePermissionOnly_forbiddenOnCreate` |
| Maker create/edit/submit lifecycle | `makerWithSubmitPermission_canCreateEditAndSubmitException` |
| Checker approve/return/reject lifecycle | `checkerWithApprovePermission_canApproveSubmittedException`, `checkerCanReturnException`, `checkerCanRejectException` |
| Self-approval denial (422) | `makerCannotSelfApproveOwnSubmission` |
| Resubmit after return | `maker_canResubmitReturnedException` |
| JWT role-claim bypass denied | `jwtRoleClaimAloneCannotBypassDatabasePermission`, `jwtRoleClaimWithWrongDbRole_forbiddenOnPlanningException` |
| Auditor view-only access | `viewerWithOnlyPlanningViewPermission_canAccessTimelineButNotCreateExceptions` |
| Immutable audit timeline fields | `immutableAuditTimeline_hasActionActorAndTimestamp` |
| Schema V163 validates cleanly | `startsAsANonWebContext...`, `theProfileNeverMigrates...` |
| Schema validation fails on corruption | `failsWhenAnAppliedMigrationsChecksumDoesNotMatchItsFile`, `reportsRatherThanAppliesAMigrationMissingFromTheHistory`, `failsOnAFailedMigrationRecordedInTheHistory` |
| Dashboard workforce counts rendered | `renders group codes and counts from workforce position API` |
| Excess badge shown | `shows excess badge when excessSeats > 0` |
| Forecast projections rendered | `renders 90-day forecast projections` |
| Workforce/forecast error states | `shows workforce error state when position API fails`, `shows forecast error state when forecast API fails` |
| Business date filter | `business date input refetches workforce position with date param` |
| Exception panel permission gating | `exception panel hidden when user has no workforce exception permissions`, `exception panel submit form shown with WORKFORCE_PLANNING_EXCEPTION_SUBMIT`, `exception panel approval controls shown with WORKFORCE_PLANNING_EXCEPTION_APPROVE` |
| PIMS dashboard no-access | `does not render workforce card when user lacks POST_MASTER_VIEW` |
| PIMS dashboard error state | `shows error message when workforce API fails` |
| Exception validation and approval | Multiple `WorkforceExceptionPanel` tests |

### Non-goals (per frozen contract)
- No posts, strength, incumbency, reservations, recruitment, separation, payroll, leave, attendance, APAR or seniority are mutated.
- Operational jcihrms database was never touched during test development.
- V1–V162 migrations are immutable and unchanged.
- Next migration slot: V164.
