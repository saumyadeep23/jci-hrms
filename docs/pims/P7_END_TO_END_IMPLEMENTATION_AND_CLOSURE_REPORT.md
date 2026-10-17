# P7 End-to-End Implementation & Closure — Scope Discovery Result

**Date:** 2026-09-26  
**P7 scope discovery:** `COMPLETE`  
**P7 closure:** `FAIL — AUTHORITATIVE_BUSINESS_SCOPE_DECISIONS_REQUIRED`  
**No P7 production, test, migration, configuration, or frontend source was changed.**

## 1. Executive summary

The authoritative current artifacts produce exactly two P7-owned gaps, matching the programme baseline. They are not small isolated implementation tickets: they are the complete Post Master delivery and complete e-Service Book replication. Source inspection shows meaningful existing components for both, but also confirms material missing business decisions and data-model choices that cannot safely be invented in P7.

P7 therefore cannot begin implementation or reach closure without an approved P7 scope decision. This is not a software regression, not a P6 regression, and not ordinary-gap remediation. It is a direct prerequisite for implementing the two assigned requirements faithfully.

## 2. Programme entry state

P4 is closed; the Scope Compliance Matrix is baselined at 186 atomic requirements; P5 is closed PASS; and the user supplied fresh P6 PG16 evidence of 54/54 PASS with CleanDatabaseBootstrapIT 7/7 PASS. P6 is therefore accepted as closed for this P7 discovery.

## 3. Scope discovery

| SCM / Gap | BRD traceability | Requirement | Current evidence | Missing behaviour / decision |
|---|---|---|---|---|
| GAP-02 | PM-001–PM-014, AC-02, G1 | Approved Post Master coding, sanctioned-strength authority, workflows and integrations | Existing `PostMaster`, `PostIncumbency`, controller, service, admin page and focused tests; current controller is role-guarded | Approved JCI post coding scheme; sanctioned-strength authority; Post-specific maker/checker hierarchy; integration contracts with recruitment, payroll and lifecycle owners. |
| GAP-03 | SB-001–SB-020, G2 | Full e-Service Book replication | Existing chronological `EmployeeServiceBook`, scoped timeline API, Service Book page, Gate C posting and test coverage | Approved service-event/confidentiality catalogue; legacy Service Book presentation/data decisions; LTC source/model; legacy-only field ownership; certificate/signature policy; historical take-on/migration policy; PDF requirements. |

`P7_REQUIREMENT_COUNT = 2`. There are no duplicates in the P7 assignment.

## 4. Current architecture to reuse

Post Master already has a single authoritative structure: `PostMaster`, `PostIncumbency`, `PostMasterService`, `PostIncumbencyService`, `PostMasterController`, repositories, the existing admin page and tests. P7 must extend those components rather than create a competing position model.

e-Service Book already has a single event-history source: `EmployeeServiceBook`, `EmployeeServiceBookService`, `LeaveServiceBookPostingService`, `ServiceBookController`, the ESS page and the DB-backed `SERVICE_BOOK_VIEW`/self-view boundary. The architecture specification requires a future aggregated read model over authoritative PIMS, Post, pay and ALMS sources—never a duplicate leave ledger or a second Service Book source.

## 5. Navigation baseline

`PIMS_UX_CONSOLIDATION_STATUS = COMPLETE`. `docs/pims/PIMS_NAVIGATION_DASHBOARD_UX_CONSOLIDATION_REPORT.md` identifies `PIMS_FUNCTIONS` as the canonical function registry. Existing Post Master (`/admin/posts`) and e-Service Book (`/service-book`) routes are already represented. P7 must use this mechanism if/when scope is approved.

## 6. Blocking scope decisions

The e-Service Book specification explicitly has status **DRAFT — FUTURE IMPLEMENTATION SPECIFICATION** and explicitly says it does not build backend services, DTOs, controllers, PDF rendering, React tabs, migrations, data migration or workflows. It identifies no current source for LTC, Service Book number allocation, several legacy fields, certification/signature handling, and some settlement dates. Choosing persistence, workflow, editing, migration, confidentiality or output rules for those items would be inventing policy.

The Post Master requirement likewise calls for approved coding, authority, maker/checker and cross-engine integration. Existing code does not supply an approved business authority model merely by having CRUD and incumbency functions.

Required decisions before P7 implementation:

1. Approved Post Master coding scheme, sanctioned-strength authority, lifecycle/maker-checker authority, and authoritative integration contracts.
2. Approved e-Service Book event catalogue and confidentiality rules.
3. Whether P7 is limited to the existing-source aggregated read model, or includes new persisted domains such as LTC and legacy-only values; for each new domain, authoritative ownership, migration and workflow rules.
4. Required output: six-tab screen, complete PDF, exports, certification/signature, historical snapshot and audit requirements.
5. Policy for Service Book number allocation, legacy physical-book migration, and fields with no authoritative source.

## 7. Requirement traceability plan after approval

For GAP-02, extend existing Post Master/Incumbency components with only the approved coding, authority, lifecycle, audit and integration behaviour; use a forward migration only if the approved model requires additional persisted facts; reuse the canonical PIMS registry and current admin route.

For GAP-03, construct one read model from already-authoritative PIMS, Post, Service Book, payroll and ALMS sources; use the existing service-book view permission and self-view rule; add persistence only for fields expressly approved as new P7-owned facts; never duplicate leave accounting, documents, ePF verification, privacy admission, RBAC or audit.

## 8. Verification, safety and handoff

No P7 source changed, so no P7 focused test selector, Flyway migration, regression or frontend execution exists to report. P6 remains accepted closed, and no P6 invariant was altered.

`P7_SOFTWARE_IMPLEMENTATION = INCOMPLETE`  
`P7_INTEGRATION = INCOMPLETE`  
`P7_VERIFICATION = NOT_STARTED_PENDING_SCOPE_DECISION`  
`P7_SOFTWARE_DEFECTS_REMAINING = NONE`  
`P7_BLOCKERS_TO_P8 = APPROVED_P7_BUSINESS_SCOPE_DECISIONS`

Safety: `SHARED_DB_WRITES = 0`; `EMPLOYEE_2801_WRITES = 0`; `DESTRUCTIVE_GIT_OPERATIONS = 0`; `COMMITS = 0`; `PUSHES = 0`; `DEPLOYMENTS = 0`; `V137_MODIFIED = NO`; `V138_MODIFIED = NO`; `TEMP_MAVEN_OVERRIDE_REMAINING = NO`.
