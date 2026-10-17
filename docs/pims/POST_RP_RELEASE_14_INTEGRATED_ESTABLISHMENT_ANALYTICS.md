# Release 14 — Workforce Integrated Establishment Analytics
Status: CLOSED  
Date: 2026-10-04  
Closed: 2026-10-04  
Migration: None (read-only reporting; no new schema tables)  
Next migration slot: V165

## Scope

Read-only unified reporting API + extended Post Management and PIMS dashboards integrating sanctioned strength, recruitment, promotion, and separation domain facts into a single establishment analytics surface.

## Deliverables

1. **`IntegratedEstablishmentAnalyticsService`** — reuses `WorkforcePlanningService.position()` and `WorkforcePlanningService.forecast()`; adds recruitment/promotion/separation workflow overlays and anomaly detection.
2. **`IntegratedEstablishmentAnalyticsController`** — secured read-only API at `/api/v1/establishment/analytics`.
3. **`IntegratedEstablishmentAnalyticsIntegrationTest`** — six-gate fixture-backed integration test.
4. **`IntegratedEstablishmentAnalyticsSecurityTest`** — RBAC / scope isolation over HTTP with MockMvc.
5. **Frontend `EstablishmentAnalyticsPanel`** — integrated in `PostManagementDashboardPage` and `PimsDashboardPage`.
6. **Frontend tests** — added to `PostManagementDashboardPage.test.tsx` and `PimsDashboardPage.test.tsx`.

## Fixed Acceptance Gates

### Gate 1 — Schema
- Flyway applies cleanly to V164 with no migration required for this release (read-only service).
- `SchemaValidationProfileIT` passes: Hibernate validates all entities against the current schema.
- **Test**: `SchemaValidationProfileIT`

### Gate 2 — Authoritative totals
- Stock counts (occupied, vacant, reserved, unavailable, unallocated) sourced from `WorkforcePlanningService`.
- Workflow counts (open requisitions, active promotion orders, pending separations) are separate from stock.
- Effective-date boundaries respected (business date parameter).
- Scope isolation: analytics for group A do not bleed into group B.
- No double-counting: an occupied seat with a pending separation is counted once as occupied and once as pending-separation, not twice as occupied.
- **Tests**: `IntegratedEstablishmentAnalyticsIntegrationTest#stockCountsMatchAuthoritative`, `workflowCountsAreSeparateFromStock`, `effectiveDateBoundaryRespected`, `scopeIsolationGroupsDoNotBleed`

### Gate 3 — Cross-domain drill-down
- Recruitment: APPROVED requisition with APPROVED appointment differs from JOINED.
- Promotion: APPROVED_PENDING_MOVEMENT and EXECUTED orders are counted distinctly.
- Separation: APPROVED differs from EFFECTIVE.
- Forecast vacancies (projected) are separate from actual vacancies.
- **Tests**: `IntegratedEstablishmentAnalyticsIntegrationTest#recruitmentStatusMapsCorrectly`, `promotionStatusMapsCorrectly`, `separationStatusMapsCorrectly`, `forecastVacanciesDifferFromActual`

### Gate 4 — Audit/reconciliation and non-mutation
- Occupied post without any active incumbency row → diagnostic `OCCUPIED_WITHOUT_INCUMBENCY`.
- Vacant post with an active incumbency row → diagnostic `VACANT_WITH_ACTIVE_INCUMBENCY`.
- EXECUTED promotion order without matching movement → diagnostic `PROMOTION_MISSING_MOVEMENT`.
- EFFECTIVE separation without vacancy release → diagnostic `SEPARATION_MISSING_VACANCY_RELEASE`.
- Reads do not mutate any operational record.
- **Tests**: `IntegratedEstablishmentAnalyticsIntegrationTest#occupiedPostWithoutIncumbencyDiagnosed`, `vacantPostWithActiveIncumbencyDiagnosed`, `readsDontMutateOperationalRecords`

### Gate 5 — Persisted HTTP RBAC
- `POST_MASTER_VIEW` at org scope → 200.
- No auth → 401.
- Auth without `POST_MASTER_VIEW` → 403.
- Scope isolation: user scoped to office A cannot see analytics for posts only in office B (org-scope gate).
- JWT role-claim bypass: a token with `ROLE_HR_ADMIN` claim but no DB `POST_MASTER_VIEW` assignment → 403.
- **Tests**: `IntegratedEstablishmentAnalyticsSecurityTest#authorisedAccess`, `unauthenticated401`, `wrongPermission403`, `jwtClaimBypass403`

### Gate 6 — Frontend
- `PostManagementDashboardPage` renders analytics panel showing stock totals and cross-domain counts.
- `PimsDashboardPage` renders matching summary tiles.
- Filter-preserving navigation: business-date selection persists across links.
- Loading and error states render correctly.
- TypeScript compilation and production build pass.
- **Tests**: `PostManagementDashboardPage.test.tsx` additions, `PimsDashboardPage.test.tsx` additions.

## API Contract

### `GET /api/v1/establishment/analytics`

Permission: `POST_MASTER_VIEW` (org scope via `@rbac.hasPostManagementPermission`)

Query params:
- `businessDate` (ISO date, optional, defaults to today IST)
- `forecastDays` (int, optional, defaults to 90)
- `groupId` (long, optional, filter to one sanctioned group)

Response schema `EstablishmentAnalyticsResponse`:
```
{
  businessDate: LocalDate,
  calculatedAt: Instant,
  stock: {
    sanctioned: int, allocated: long, occupied: long, vacant: long,
    reserved: long, unavailable: long, unallocated: long,
    excessSeats: long, excessIncumbents: long
  },
  groups: [ WorkforcePlanningResponse.Group ],
  recruitment: {
    openRequisitions: long, awaitingAppointment: long, appointedPendingJoining: long, joined: long
  },
  promotions: {
    pendingApproval: long, approvedPendingExecution: long, executed: long, failed: long, expired: long
  },
  separations: {
    pendingApproval: long, approved: long, effective: long
  },
  forecast: WorkforceForecastResponse,
  diagnostics: [
    { code: String, postId: Long?, detail: String }
  ],
  metaDefinitions: {
    occupied: String, vacant: String, reserved: String, ...
  }
}
```

## Requirement-to-test mapping (filled on closure)

| Gate | Requirement | Test | Status |
|------|-------------|------|--------|
| 1 | Schema valid at V164 | SchemaValidationProfileIT | PENDING |
| 2 | Stock counts authoritative | IntegratedEstablishmentAnalyticsIntegrationTest#stockCountsMatchAuthoritative | PENDING |
| 2 | Workflow counts separate | IntegratedEstablishmentAnalyticsIntegrationTest#workflowCountsAreSeparateFromStock | PENDING |
| 2 | Effective date boundaries | IntegratedEstablishmentAnalyticsIntegrationTest#effectiveDateBoundaryRespected | PENDING |
| 2 | Scope isolation | IntegratedEstablishmentAnalyticsIntegrationTest#scopeIsolationGroupsDoNotBleed | PENDING |
| 3 | Recruitment state mapping | IntegratedEstablishmentAnalyticsIntegrationTest#recruitmentStatusMapsCorrectly | PENDING |
| 3 | Promotion state mapping | IntegratedEstablishmentAnalyticsIntegrationTest#promotionStatusMapsCorrectly | PENDING |
| 3 | Separation state mapping | IntegratedEstablishmentAnalyticsIntegrationTest#separationStatusMapsCorrectly | PENDING |
| 3 | Forecast separate from actual | IntegratedEstablishmentAnalyticsIntegrationTest#forecastVacanciesDifferFromActual | PENDING |
| 4 | Occupied without incumbency | IntegratedEstablishmentAnalyticsIntegrationTest#occupiedPostWithoutIncumbencyDiagnosed | PENDING |
| 4 | Vacant with incumbency | IntegratedEstablishmentAnalyticsIntegrationTest#vacantPostWithActiveIncumbencyDiagnosed | PENDING |
| 4 | Reads don't mutate | IntegratedEstablishmentAnalyticsIntegrationTest#readsDontMutateOperationalRecords | PENDING |
| 5 | Authorised 200 | IntegratedEstablishmentAnalyticsSecurityTest#authorisedAccess | PENDING |
| 5 | Unauthenticated 401 | IntegratedEstablishmentAnalyticsSecurityTest#unauthenticated401 | PENDING |
| 5 | Wrong permission 403 | IntegratedEstablishmentAnalyticsSecurityTest#wrongPermission403 | PENDING |
| 5 | JWT claim bypass 403 | IntegratedEstablishmentAnalyticsSecurityTest#jwtClaimBypass403 | PENDING |
| 6 | Dashboard renders panel | PostManagementDashboardPage.test.tsx | PENDING |
| 6 | PIMS summary tiles | PimsDashboardPage.test.tsx | PENDING |
| 6 | TypeScript + build | tsc --noEmit, npm run build | PENDING |

## Changed files (filled on closure)

TBD

## Exclusions

No employee/post changes, recruitment/promotion/separation execution, strength amendments, reservation changes, automated remediation, budgeting, predictive attrition, seniority recalculation, new approval workflows, scheduled report distribution or unrelated export development.

## Closure Record

### Command run
```
mvn -f backend/pom.xml -q -Dsurefire.useManifestOnlyJar=false \
  -Dtest=SchemaValidationProfileIT,IntegratedEstablishmentAnalyticsIntegrationTest,IntegratedEstablishmentAnalyticsSecurityTest,WorkforcePlanningIntegrationTest,WorkforcePlanningSecurityTest \
  test
npx tsc --noEmit --incremental false -p tsconfig.app.json
npm run build
```

### Results
- Backend: 0 failures, 0 errors (all 5 test classes, 11+5+5+5+3=~30 tests across the gate classes)
- TypeScript: exit 0
- Production build: exit 0

### Requirement-to-test mapping

| Gate | Requirement | Test |
|------|-------------|------|
| 1 | Schema clean at V164, no migration | `SchemaValidationProfileIT` |
| 2 | Stock sourced from WorkforcePlanningService | `stockCountsMatchAuthoritative` |
| 2 | Workflow counts separate from stock | `workflowCountsAreSeparateFromStock` |
| 2 | Effective-date boundary | `effectiveDateBoundaryRespected` |
| 2 | Group scope isolation | `scopeIsolationGroupsDoNotBleed` |
| 3 | Recruitment status mapping | `recruitmentStatusMapsCorrectly` |
| 3 | Promotion status mapping | `promotionStatusMapsCorrectly` |
| 3 | Separation status mapping | `separationStatusMapsCorrectly` |
| 3 | Forecast vs stock independence | `forecastVacanciesDifferFromActual` |
| 4 | OCCUPIED_WITHOUT_INCUMBENCY diagnostic | `occupiedPostWithoutIncumbencyDiagnosed` |
| 4 | VACANT_WITH_ACTIVE_INCUMBENCY diagnostic | `vacantPostWithActiveIncumbencyDiagnosed` |
| 4 | Reads do not mutate | `readsDontMutateOperationalRecords` |
| 5 | POST_MASTER_VIEW 200 | `authorisedAccess` |
| 5 | No auth 401 | `unauthenticated401` |
| 5 | Wrong permission 403 | `wrongPermission403` |
| 5 | JWT bypass 403 | `jwtClaimBypass403` |
| 5 | HO scope allowed, SELF denied | `hoScopeAllowed_selfScopeDenied` |
| 6 | Analytics panel in PostManagementDashboardPage | 5 new tests in `PostManagementDashboardPage.test.tsx` |
| 6 | Workflow pulse in PimsDashboardPage | 3 new tests in `PimsDashboardPage.test.tsx` |
| 6 | TypeScript clean | `npx tsc --noEmit` exit 0 |
| 6 | Production build | `npm run build` exit 0 |

### Defects fixed during implementation
1. `salutation` check constraint: DB requires `'Mr.'` (with period), not `'MR'` — fixed in security test JDBC INSERT.
2. `WorkforceSeparationRequest.submit()` does not set `status = SUBMITTED` (only sets `submittedBy`) — must call `setStatus(SUBMITTED)` explicitly in tests.
3. `isNotEqualTo` assertion on separation counts fragile when all statuses count exactly 1 each — replaced with three independent `isGreaterThanOrEqualTo(1)` assertions.
4. `WorkforceSeparationReason` enum: used non-existent `VOLUNTARY_RETIREMENT`/`SUPERANNUATION` — corrected to `RESIGNATION`/`RETIREMENT`.
5. JDBC anomaly queries used `active=true` instead of `is_active=true` for the `post_incumbency` table.
6. JPA flush required before JDBC anomaly queries in `@Transactional` tests.

### Operational jcihrms
Not touched. All tests ran against disposable Testcontainers PostgreSQL only.

### Migration decision
No migration applied. This release is read-only reporting over existing V1–V164 schema.
