# PIMS module: implementation, data, events, dashboards and access

Reference date: 4 October 2026. Baseline: operational Flyway V164. Audience: HR, Establishment, IT and application administrators.

## 1. Status and evidence

PIMS has implemented employee-data governance, electronic personal files, Post Management, sanctioned establishment, R&P, workforce lifecycle, seniority and integrated analytics. This does not mean every requirement of the full PIMS BRD is complete.

Evidence levels used here:

- **Source confirmed:** current entities, migrations, controllers, services and routes inspected for this document.
- **Reported closure:** supplied release reports record passing acceptance tests; this documentation task does not rerun those suites.
- **Operational schema:** read-only database metadata in the companion dictionary records the deployed structure and permission catalogue. It does not establish that all business configuration or the currently running binary is complete.

V160–V164 were operationally applied through Flyway in this conversation, with validate-only Hibernate startup checks. Release 14 is read-only and required no V165. V165 is the next available slot, not an existing release migration.

| Functional area | Present implementation | Qualification |
|---|---|---|
| Employee directory and particulars | Employee records, profile/directory, personal and associated domain records | Operational field completeness and approved mandatory rules need HR validation |
| Employee change governance | Bank, qualification, family/nominee and personal-particular change requests; evidence, independent decisions, verification/locking | Per-domain rules and scopes apply; this is not unrestricted master editing |
| Migrated-data take-on | Domain verification workspace, provenance, verified baseline locking and governed corrections | Completion is employee/domain-specific, not implied by deployment |
| e-Personal File | Document versions, evidence linkage, verification, security intake, retention/holds/disposition mechanisms | Policy approvals and operational storage/security assurance remain separate |
| Post Management | Permanent seat identity, business code, creation/identity requests, hierarchy, authority, roster, reconciliation, movements and audit | Seats and incumbents are separate facts |
| Sanctioned establishment | Scale groups, permitted combinations, strength requests/history and effective group assignments | Approved strength is not the count of existing post-master rows |
| R&P foundation and eligibility | Governed rules, effective versions, exact scope and grade/path checks, vacancy diagnostics | Eligibility preview is not promotion authorization |
| R&P cases | Frozen vacancy/candidate snapshots, scoring, proceedings, panels and drift checks | DPC composition and sealed cover are outside HRMS |
| Promotion execution | Orders, reservations, deferred execution, retries, audit and seniority signals | POST-07 remains the movement/incumbency execution path |
| Recruitment/appointment | Existing V161 requisition/appointment/joining foundation and UI remain in source | User has now excluded recruitment from future HRMS expansion; existing functionality has not been removed |
| Separation | Retirement, resignation, termination, death and deputation-out requests; approval, seat release and audit | Settlement/reimbursement processing is outside this release |
| Workforce planning | Counts, retirement/separation forecasts, exceptions and timeline | Historical and aggregation qualifications appear in section 8 |
| Seniority | Draft entries, provisional/final snapshots, representations, decisions, publication and Release 8 adapter | Requires approved ordering evidence, period and authority configuration |
| Integrated analytics | Shared stock calculations plus recruitment/promotion/separation summaries and anomalies | Reports read existing sources; they do not correct them |
| Service Book | Existing chronological employment-event log and scoped page | Full legacy-format replication is pending |
| LTC | Proposed next work, not delivered by Releases 1–14 | Sanction workflow before full Service Book; bill module owns reimbursement |

## 2. How functions are factored

### Employee and documentary facts

`employees` is the employee identity anchor. Associated records represent addresses, qualifications, bank accounts, family/nominees, recruitment/service/superannuation details and other employee facts. Governed requests retain proposed changes until the appropriate approval. Electronic personal-file evidence is reused rather than creating a separate document repository for every workflow.

The existing Service Book is an event history. It is not yet the complete physical Service Book's multi-part presentation, LTC account and certified PDF.

### Seats, capacity and people

`post_master` represents an individual seat. `post_incumbency` records who holds that seat, assignment type and effective period. Permanent post number, business code, designation/pay scale and hierarchy have distinct meanings. Code/version history preserves changes.

Sanctioned scale groups define shared approved capacity and permitted combinations. Effective post-group assignments allocate actual seats against those groups. A sanctioned balance may exist without a corresponding created seat. Promotion within a clubbed group and entry from another feeder grade require the approved R&P path; membership alone grants no promotion.

Operational reporting, administrative reporting and accepting-authority links are separate post references. Authority configurations link authority types/scopes to posts; the holder is resolved from eligible incumbency. Head of Organisation terminates the approved reporting chain. Routing uses authoritative post facts while existing persisted route snapshots retain their history.

### Requests, snapshots and execution

Creation/identity changes, strength, authority, roster and R&P rules follow their own maker/checker requests. Approval applies the relevant domain change and records evidence/history. A request is not interchangeable with an approved master fact.

R&P cases freeze vacancy and candidate evidence. Panels authorize consideration outcomes, not direct post changes. Promotion orders orchestrate the existing POST-07 movement service and use persisted target reservations. Separation likewise uses movement/release logic rather than deleting a seat.

Seniority publication creates versioned entries. Release 8 consumes authoritative compatible seniority versions; existing frozen cases keep their referenced version and candidate snapshots.

## 3. Data definition and interpretation

The companion [database dictionary](PIMS_DATABASE_DICTIONARY.md) lists actual deployed columns, SQL types, nullability, defaults, constraints and views. [Column CSV](PIMS_DATABASE_COLUMNS.csv) supports filtering. [Role grants CSV](PIMS_ROLE_PERMISSION_GRANTS.csv) records catalogue grants, not individual employee assignments.

| Data classification | Meaning | Examples |
|---|---|---|
| Identity/master | Current authoritative domain anchor | employees, post_master, sanctioned scale groups |
| Request | Proposed action and approval lifecycle | post_creation_requests, post_movement_requests, workforce_separation_requests |
| Effective history | A fact valid over a business-date period | post_incumbency, post_scale_group_assignments, strength as-of rows, authority configurations |
| Immutable snapshot/version | Evidence frozen at approval/publication/cutoff | post_master_version, R&P vacancy/candidate snapshots, seniority versions/entries |
| Event/outbox | Committed change awaiting consumers | post_movement_events, promotion seniority signals |
| Consumer ledger | Per-consumer delivery/retry evidence | post_movement_event_consumptions |
| Audit | Actor/action/evidence before and after a transition | post_audit_event, separation/planning/seniority audit tables |
| Derived report/view | Calculated result; no independent authority to change masters | workforce position, establishment analytics, database views |

Common column meanings:

| Column convention | Definition |
|---|---|
| id / *_id | Database identity or reference; interpret against listed FK constraints |
| employee_id / post_id | Employee subject and seat; neither substitutes for the other |
| post_number | Permanent seat identifier; business post code can change separately |
| effective_from/to, start/end dates | Business validity; check the owning service/query for inclusive versus exclusive end semantics |
| created_at / approved_at / processed_at | Recorded instants, not entitlement dates |
| status / order_status / case_status | Owning workflow state; similarly named states across domains are not equivalent |
| version | Usually optimistic concurrency; version_number can instead identify a published historical version |
| snapshot_json / before_state / after_state | Frozen structured evidence; retention does not make every current live fact historical |
| idempotency_key / correlation_key | Replay protection or request tracing, subject to actual unique constraints |
| actor / *_by / actor_role | Authenticated actor and attribution; role catalogue alone does not authorize an individual |

PostgreSQL TIMESTAMPTZ stores an instant; displayed UTC is not loss of IST time. Render audit dates in Asia/Kolkata, keep date-only business facts as DATE, and avoid adding 05:30 to stored instants. PostgreSQL session timezone affects display, not the underlying instant.

## 4. Event-based interactions

| Trigger | Producer / persistence | Consumer or effect | Boundary |
|---|---|---|---|
| Post request approval | Post creation/identity service, request/master/code/version/audit | Approved seat facts and hierarchy become available to routing and reports | Preserve old versions and request evidence |
| Strength approval | Strength request plus effective read model | Capacity and eligibility read approved strength | Never equate strength with created-seat count |
| Movement commitment | POST-07 movement request/service and post_movement_events | Source/target incumbency and vacancy changes; consumer work follows committed event | Transaction and idempotency belong to movement workflow |
| Consumer processing | post_movement_event_consumptions | Per-consumer status, attempts, errors, processed time | V145 generic outbox fields remain separate from V148 ledger |
| Promotion execution | Order orchestrator invokes POST-07; reservation consumed; seniority signal emitted | Movement consumers and later seniority integration | Approval/reservation must not create an early incumbent |
| Separation takes effect | Separation service invokes movement RELEASE | Incumbency ends and existing seat becomes vacant | Seat survives; no automatic settlement |
| Seniority publication | Version header and version entries | Production seniority adapter supplies case candidates | Published history/frozen case evidence must be retained |
| Planning exception decision | Exception request and audit | Records governance decision | Does not increase sanctioned capacity or alter seats |
| Analytics read | Planning/analytics services and source repositories | Dashboard response and diagnostics | Read operation, not a reconciliation command |
| LTC sanction / approved bill (future) | LTC sanction; bill system approved reimbursement | Service Book receives sanction/ref and approved amount evidence | Bill system is authoritative; idempotent sanction-reference linkage required |

Payroll movement inputs retain existing effective/mid-month processing. Leave/attendance routing retains persisted historical snapshots. No claim is made that every integration is asynchronous: some use direct service calls or query existing authoritative facts. The source index below identifies actual event and service classes.

## 5. Dashboard design

| Surface | Purpose | Data / access |
|---|---|---|
| PIMS dashboard | Employee/personnel entry point and workforce summary | Shared workforce/analytics APIs, permission-controlled panels and links |
| Post Management dashboard | Establishment detail: seats, requests, capacity, forecasts, exceptions and integrated workflow summaries | Existing dashboard extended; no competing seat model |
| Function pages | Detailed registers, requests, approvals, roster, movement, authority, R&P, seniority and history | Route and component permissions plus server-side authorization |
| Exception panel | Maker actions, checker decisions and timeline | Planning exception endpoints; maker ownership and allowed states apply |
| Integrated analytics panel | Stock totals, separate workflow counts and anomaly diagnostics | IntegratedEstablishmentAnalyticsService reuses WorkforcePlanningService |

`PostManagementLayout` filters tabs against `/auth/me` permissions using any listed permission. `App.tsx` separately guards routes. These are presentation/access layers; backend authorization remains authoritative. A visible tab does not prove permission to approve or execute.

Business-date selection and source definitions should accompany figures. Forecasts are projections; workflow approval is not joining/execution. Current implementation limitations in section 8 matter when interpreting filtered totals.

## 6. RBAC mapping

The exact current controller guard inventory is in [controller access appendix](PIMS_CONTROLLER_ACCESS.md). Deployed role/permission catalogue grants are in the dictionary/CSV. Individual access additionally depends on authenticated employee mapping, active user-role assignment, scope and domain ownership/state.

| Function | Principal permissions | Typical separation |
|---|---|---|
| Post register/report/history | POST_MASTER_VIEW, POST_REPORT_VIEW | Read separate from write |
| Post requests | POST_REQUEST_SUBMIT/VIEW/APPROVE | Maker versus checker |
| Movement | POST_MOVEMENT_VIEW/SUBMIT/APPROVE | Independent approval; authoritative execution service |
| Authority | POST_AUTHORITY_VIEW/SUBMIT/APPROVE | Personnel maker, HR checker; holder derived from post |
| Strength | POST_ESTABLISHMENT_VIEW/SUBMIT/APPROVE | Approved capacity governance |
| R&P rules/eligibility | POST_RP_VIEW/SUBMIT/APPROVE | Read preview versus rule approval |
| Case/panel | POST_RP_CASE_VIEW/CREATE/RECORD/APPROVE | HR_MAKER_PERS prepares; HR_ADMIN_PERS records; HR_ADMIN approves |
| Promotion orders | POST_RP_ORDER_* | Maker, approver and executor controls; see deployed grants and service guards |
| Separation | WORKFORCE_SEPARATION_VIEW/SUBMIT/APPROVE | HR_ADMIN_PERS submit; HR_ADMIN approve; AUDITOR view |
| Planning reads | POST_MASTER_VIEW in current controllers | Do not assume WORKFORCE_PLANNING_VIEW is the guard for every read |
| Planning exceptions | WORKFORCE_PLANNING_EXCEPTION_SUBMIT/APPROVE; WORKFORCE_PLANNING_VIEW timeline | Personnel maker; HR checker; independent decision |
| Seniority | SENIORITY_VIEW/PREPARE/PUBLISH_PROVISIONAL/DECIDE_REPRESENTATION/FINAL_APPROVE/EXTEND | Maker prepares; personnel reviews/publishes; HR approves |
| Own seniority representation | Authenticated endpoint plus service ownership rules | Employee can act on own entry only |
| Employee/document governance | PERSONNEL_CHANGE_*, PIMS_DATA_VERIFY_*, PERSONAL_FILE_* and domain-specific guards | Consult controller appendix; scopes vary by domain |

`RbacSecurity.hasPostManagementPermission` requires an active persisted assignment granting the permission at organisation scope. It does not implement arbitrary department/RO access merely because a report supports filters. Other personnel APIs use their own target-scope evaluators. JWT role claims and frontend hiding are not substitutes for persisted permission checks.

## 7. Pending scope and operational attention

LTC is the agreed next domain. Implement sanction governance first; TA/DA bills remain the reimbursement authority. Capture/link approved bill reference, amount, approval instant and source identifier by LTC sanction reference, including duplicate/adjustment handling. No LTC schema/workflow is asserted here as delivered.

Full e-Service Book replication follows LTC. Existing specification remains a future implementation document. Legacy presentation/PDF, LTC references, historical take-on and certification policies require frozen scope. Recruitment expansion is excluded by the user's latest decision; existing V161 code is documented for inventory only.

Operational setup still needs approved groups/rules, authority hierarchy, incumbent facts, seniority sources and configured representation periods/competent authority. Acceptance evidence does not replace HR UAT with actual roles/data. Privacy, records retention, independent VAPT and infrastructure recovery/custody evidence remain separate assurance work.

Older PIMS scope/compliance and P7 discovery documents predate Releases 1–14. They must not be used to classify current Post Management as wholly absent. This reference does not silently alter those historical documents.

## 8. Source-observed qualifications requiring attention

These findings are documentation observations, not fixes or a reopening of previously accepted release scope:

1. Workforce position uses effective strength/group assignments but current PostMaster active/vacancy state. Occupied count is derived from seat status, not independent historical substantive-incumbency count. Complete point-in-time interpretation needs explicit qualification.
2. Missing strength history falls back to current sanctioned number and emits a diagnostic; this value is not an authoritative historical reconstruction.
3. Reserved seats can contribute both to the non-VACANT/non-OCCUPIED count and the additional reservation count in `unavailable`. Review this before treating categories as disjoint.
4. Integrated analytics `groupId` filters stock groups. Recruitment/promotion/separation summaries, forecast and anomaly queries are currently global; do not label the entire response group-scoped.
5. Recruitment query exceptions return zero; several anomaly query exceptions are ignored. Zero/absence can therefore hide query failure.
6. Forecast uses current active substantive incumbency for retirement and retains only the earliest deduplicated entry; it does not merge all source evidence for the same employee/seat.
7. Promotion/separation routes exist in App.tsx but the inspected PostManagementLayout tab list omits dedicated promotion-order/separation tabs. Navigation may exist elsewhere; route availability and this tab list differ.
8. Planning exception audit currently persists the literal `DB_RESOLVED` in actor_role from the controller. This is a marker, not the exact assigned role code. DB-backed endpoint authorization and precise audit role attribution are separate concerns.

## 8A. Function-to-data interaction map

| Function | Main source data | Written evidence / downstream interaction |
|---|---|---|
| Employee verification | employees and associated domain rows, pims_domain_verifications/config/issues | Verification/evidence links and locked baseline; later corrections use governed requests |
| Document lifecycle | employee_documents, document_types, visibility rules, retention policies | Hold/disposition/purge-attempt records; document/evidence references reused by workflows |
| Service timeline | employee_service_book | Employment events; future full Service Book will aggregate other sources |
| Post identity | post_master, post_creation_requests | post_master_version, post_code_history, post_audit_event |
| Reporting hierarchy | PostMaster links and proposed request links | Approval updates approved links; diagnostics/preview read descendants and routing impact |
| Authority routing | post_authority_configuration and request, post_incumbency | Approved configuration then read-only incumbent resolution; route snapshot ownership remains in consuming workflow |
| Movement | post_movement_requests, post_master, post_incumbency | post_movement_events; per-consumer ledger and payroll/movement integration |
| Capacity | sanctioned_scale_groups, allowed combinations, as-of history, post_scale_group_assignments | Strength requests and approved history; calculations consume effective assignments |
| R&P eligibility | Approved rule set, feeder facts and capacity | Preview only; no reservation or promotion write |
| Case/panel | rp_case, vacancy/candidate snapshots, seniority version | Assessment/proceeding evidence and panel/header entries |
| Promotion | rp_promotion_orders and panel entries | Reservation, order audit, POST-07 movement and seniority outbox signal |
| Existing recruitment | recruitment_requisitions/appointments and controlled post request | Joining goes through existing movement flow; no expansion planned |
| Separation | workforce_separation_requests and substantive seat | workforce_separation_audit, movement RELEASE and vacancy outcome |
| Planning | Effective group/strength, posts/reservations, employee superannuation, approved separation | Read results; exceptions/audit record decisions without capacity changes |
| Seniority | Draft entries, appointment/source references | Version headers/entries, representations, extensions and register audit; adapter supplies Release 8 candidates |

Physical FK relationships, CHECK values and partial indexes in the dictionary should be read alongside this interaction map. A history/audit table's existence alone does not prove every state is immutable under every access path.

## 9. Source index

- frontend/src/App.tsx — route guards and function inventory.
- frontend/src/components/pims/PostManagementLayout.tsx — tabs and permission visibility.
- frontend/src/pages/pims/PimsDashboardPage.tsx and post-management/PostManagementDashboardPage.tsx — dashboard integration.
- backend/src/main/java/in/gov/jci/hrms/service/WorkforcePlanningService.java — position and forecast calculation.
- backend/src/main/java/in/gov/jci/hrms/service/IntegratedEstablishmentAnalyticsService.java — workflow overlays and anomalies.
- backend/src/main/java/in/gov/jci/hrms/security/RbacSecurity.java — persisted authorization and scope semantics.
- backend/src/main/java/in/gov/jci/hrms/entity/PostMovementEventConsumption.java and V148 migration — consumer ledger.
- backend/src/main/resources/db/migration/V160 through V164 — promotion, recruitment, separation, planning and seniority schemas.
- docs/pims/POST_RP_RELEASE_09 through POST_RP_RELEASE_14 documents — release evidence and frozen scopes.
- docs/architecture/E_SERVICE_BOOK_SPECIFICATION.md — full Service Book future scope.

The generated appendices capture physical definitions and controller annotations. SQL constraints and code remain authoritative where explanatory prose is less specific. No operational business data is included in these appendices.
