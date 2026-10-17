# JCI HRMS Enterprise RBAC / Module / Page / Action Access Audit

**Gate:** Pre-PIMS Phase 2B-2 verification.  
**Audit type:** source and safe live-read verification only.  
**Date:** 2026-09-23.  
**Companion detailed matrix:** `docs/security/JCI_HRMS_ROLE_ACCESS_MATRIX.md` and CSV.

## 1. Executive status

The application has a sound **database-backed permission and scope evaluator** for newer APIs, but the implementation is mixed: many older controllers and frontend routes still use legacy role strings that do not match the current 18-role database catalogue. Therefore access control cannot be certified end-to-end.

| Item | Result |
|---|---|
| Backend health | PASS — `GET /actuator/health` returned 200 |
| No-token protected identity endpoint | PASS — `GET /api/auth/me` returned 401 |
| Shared database writes by this audit | ZERO |
| Employee 2801 automated writes | ZERO |
| Overall gate | **CRITICAL_REMEDIATION_REQUIRED** |

## 2. Authentication architecture

`SecurityConfig` enables Spring method security and stateless OAuth2 resource-server JWT validation. It permits only health, CORS preflight, login/logout, activation and password setup/reset paths before authentication; all other paths require an authenticated JWT. `CookieBearerTokenResolver` resolves the cookie/bearer token. `JwtRoleConverter` supplies legacy authorities, while the newer `RbacSecurity` resolves the JWT `employee_id` to `ApplicationUser` and database `user_role_assignments` before allowing a permission.

This audit safely proved a no-token 401. It did **not** mint, print, or inspect a JWT, secret, password, or refresh token. Login-to-authority was previously covered by focused frontend tests, but an independent live role matrix needs isolated identities and is not claimed as executed here.

## 3. Authorization architecture

| Layer | Actual mechanism | Assessment |
|---|---|---|
| HTTP baseline | `SecurityFilterChain`: authenticated unless explicit public matcher | PASS |
| Method authorization | `@EnableMethodSecurity`; controller `@PreAuthorize` | PARTIAL — coverage is mixed |
| New business authorization | `@rbac.hasPermission(...)` / `hasPermissionInScope(...)` | PASS where used |
| Legacy authorization | `hasRole` / `hasAnyRole` hardcoded strings | PARTIAL / drift risk |
| Identity resolution | authenticated JWT `employee_id` → `ApplicationUser` | PASS by design |
| Frontend | `AuthContext`, `ProtectedRoute`, sidebar configuration | UX only; inconsistent role/permission mix |
| Audit infrastructure | `AuditLogRecorder` / entity auditing | PARTIAL; privileged-action coverage not demonstrated for every workflow |

Frontend access is not treated as authorization evidence. Backend endpoint guards are the only source of a `PASS` for a protected action.

## 4. Actual role inventory

**ACTUAL_ROLE_COUNT = 18**

**ACTUAL_ROLES =** `SYSTEM_ADMIN`, `USER`, `HR_ADMIN`, `HR_ADMIN_PERS`, `HR_MAKER_PERS`, `HR_ADMIN_BILL`, `HR_MAKER_BILL`, `HR_ADMIN_EST`, `HR_MAKER_EST`, `FIN_ADMIN`, `FIN_ADMIN_CPF`, `FIN_MAKER_CPF`, `FIN_ADMIN_DISB`, `FIN_MAKER_DISB`, `JCIECCS_ADMIN`, `JCIECCS_MAKER`, `IT_ADMIN_STORE`, `IT_MAKER_STORE`.

Evidence: `V94__rbac_core_schema.sql` inserts these 18 rows. No additional `roles` seed was found in the audited migration set.

Important drift: `EMPLOYEE`, `SUPER_ADMIN`, `FINANCE_ADMIN`, `CPF_ADMIN`, `COOP_ADMIN`, and `BILL_SUPERVISOR` are used in legacy source guards but are not rows in this catalogue. They must not be assumed to be valid current application roles.

## 5. Permission inventory

Core groups seeded in V94: `USER_*`, employee self-view, attendance, leave, payroll, CPF, disbursement, and `JCIECCS_*`. Later migrations add operational permissions including `SERVICE_BOOK_VIEW`, `PERSONNEL_CHANGE_*`, `LEAVE_POLICY_*`, `LEAVE_RECONCILIATION_*`, `LEAVE_ACCRUAL_*`, `ATTENDANCE_PERIOD_*`, `ATTENDANCE_LATE_CONDONATION_*`, `LATE_CONDONATION_*`, and `DISBURSEMENT_*` actions.

The permission-centric table in the companion matrix maps each materially enforced family to receiver roles and controller evidence. **PERMISSION INVENTORY = INCOMPLETE**: a full SQL extraction from an applied database was deliberately not run, and not every legacy controller was migrated to permission guards.

## 6. Scope model

| Scope | Actual semantics | Enforcement | Result |
|---|---|---|---|
| SELF | caller employee ID equals target employee ID | `RbacSecurity.scopeCovers`; self security helpers | PASS by source inspection |
| OFFICE | target employee `regionalOffice.id` equals assignment `scope_value` | `RbacSecurity.officeMatches` | PASS by source inspection |
| REGION | no supporting organization entity; always denies | `scopeCovers`: `REGION -> false` | **UNRESOLVED_FAIL_CLOSED** |
| HO | target employee has `HEAD_OFFICE` office type | `targetIsHeadOffice` | PASS by source inspection |
| ALL_JCI | unrestricted target coverage | `scopeCovers` | PASS by source inspection |

HO and ALL_JCI are not interchangeable in `RbacSecurity`. Legacy `hasRole` controllers often do not call the scope evaluator, so they are scoped **PARTIAL**, not PASS.

## 7. Module and route inventory

| Module code | Module / representative routes | Backend API family | Frontend entry | Current mechanism | Status |
|---|---|---|---|---|---|
| DASH | `/` | dashboard APIs | Dashboard | authenticated route | PARTIAL |
| ESS | `/profile`, `/leaves`, `/attendance`, `/ess/*` | self-service, leave, punch | ALL_STAFF navigation | self / permission mixed | PARTIAL |
| PIMS | `/pims`, `/employees`, `/admin/pims/*`, `/reports/pims` | employee, movement, onboarding, change requests | PIMS Workspace | mostly `HR_ADMIN` route role | INCONSISTENT |
| ALMS | `/attendance/*`, `/leave/*`, `/leave-approvals` | attendance, leave, period, reconciliation | attendance/leave groups | permission + legacy role mixed | PARTIAL |
| PAYROLL | `/payroll`, `/admin/payroll/*` | batch, run, masters | payroll navigation | legacy role strings + some permissions | INCONSISTENT |
| CPF | `/payroll/trust/*`, `/pf-statement` | trust/member/ledger/loan | CPF navigation | legacy + new roles mixed | INCONSISTENT |
| JCIECCS | `/jcieccs/*` | membership, loans, recovery, settlement | co-op navigation | role groups / partial permission migration | PARTIAL |
| SERVICE_BOOK | ESS record and employee timeline | service-book APIs | ESS/PIMS | self or `SERVICE_BOOK_VIEW` in scope | PASS where guarded |
| DISB | `/leave/financial-processing` | supplementary disbursement | permission navigation | `DISBURSEMENT_*` | PASS for audited controller |
| ADMIN | `/admin/users`, role administration | user/onboarding/RBAC APIs | USER_VIEW navigation | `USER_*` permissions | PARTIAL |
| EST / STORE | no complete distinct functional workspace found | master endpoints only / none | no verified workspace | no effective end-to-end grants | NOT_IMPLEMENTED |

## 8. Master module/page/action matrix

| Module | Page/function | Route | Action | Role / permission | Scope | Frontend guard | Backend endpoint guard | Maker/checker | Audit | Status | Evidence |
|---|---|---|---|---|---|---|---|---|---|---|---|
| ESS | Leave / RH / station leave | `/leaves` | apply, withdraw | USER / `LEAVE_SELF_APPLY` | SELF | ALL_STAFF | permission/self guard | applicant | partial | PASS | `LeaveApplicationController`, `StationLeaveController` |
| ESS | Attendance | `/attendance` | punch, regularize | USER / attendance self permissions | SELF | ALL_STAFF | authenticated/self/permission mixed | applicant | partial | PARTIAL | `MobilePunchController` |
| PIMS | Workspace / employee admin | `/pims`, `/employees` | view/create/edit | HR_ADMIN | legacy no uniform scope | HR_ADMIN | `hasRole('HR_ADMIN')` families | N/A | partial | PARTIAL | `App.tsx`, `EmployeeController` |
| PIMS | Bank/family/qualification requests | admin queues | view/prepare/approve/reject | HR_MAKER_PERS / HR_ADMIN_PERS; `PERSONNEL_CHANGE_*` | `hasPermissionInScope` target | PIMS navigation incomplete | permission guard + target scope | maker/checker | partial | PASS backend / PARTIAL UX | change-request admin controllers |
| ALMS | Attendance period | `/attendance/periods` | prepare/finalise/reopen | `ATTENDANCE_PERIOD_*` | role assignment scope not target-specific | role + permission | permission guard | maker/checker | partial | PARTIAL | `AttendancePeriodController`, V120 |
| ALMS | Late condonation | `/leave/administration` | prepare/submit/review/forward/post/close | `LATE_CONDONATION_*` | filtered in scope for records | permission navigation | permission and scope guards | maker/checker | partial | PARTIAL | `LateCondonationController`, V115 |
| ALMS | Leave policy/reconciliation | admin leave pages | propose/approve/verify/activate | `LEAVE_POLICY_*`, `LEAVE_RECONCILIATION_*` | policy requires ALL_JCI; record scope checked | permission navigation | permission guards; reconciliation filters target scope | maker/checker | partial | PARTIAL | V122/V123 controllers |
| PAYROLL | Batch/run | `/payroll` | compute/finalize/reverse | canonical bill permissions vs legacy role guards | inconsistent | legacy groups | mixed | maker/checker intended | unresolved | FAIL | V94; `PayrollBatchController`, `PayrollRunController` |
| CPF | Trust/loan/interest | `/payroll/trust/*` | prepare/sanction/disburse/post/reverse | canonical CPF permissions vs legacy CPF roles | inconsistent | legacy groups | mixed | maker/checker intended | unresolved | FAIL | V94; CPF controllers |
| JCIECCS | lifecycle | `/jcieccs/*` | prepare/approve/reverse/reconcile/settle | `JCIECCS_*` | assignment scope | role navigation | partial permission migration | maker/checker | partial | PARTIAL | V94; `JciEccsMemberController` |
| DISB | supplementary disbursement | `/leave/financial-processing` | verify payee/authorize/pay/fail/reverse | `DISBURSEMENT_PREPARE/AUTHORIZE/REVERSE` | assignment scope | permission guard | permission guard | maker/checker separation | partial | PASS | `SupplementaryDisbursementController` |
| ADMIN | users/roles | `/admin/users` | view/provision/invite/revoke/assign role | `USER_*` | assignment scope; role assignment global by permission | USER_VIEW | `USER_*` | no maker/checker | audit recorder | PARTIAL | `AdminUserController`, `AdminUserRoleController`, `AdminOnboardingController` |

## 9. Role-centric matrix

The companion matrix contains the action-level role table. Summary:

| Role | Effective current purpose | Approval / high-risk authority | Explicit prohibition / risk |
|---|---|---|---|
| USER | employee self-service | none | no HR, payroll, CPF or administration authority |
| HR_MAKER_PERS | personnel/ALMS prepare | no final personnel approval | PIMS navigation is not role-aligned |
| HR_ADMIN_PERS | personnel/ALMS checker | personnel change, period, policy/reconciliation actions per permissions | no full PIMS merely by name |
| HR_MAKER_EST / HR_ADMIN_EST | establishment | none proved | no current effective grants |
| HR_MAKER_BILL / HR_ADMIN_BILL | payroll maker/checker | prepare vs finalise/reverse intended | legacy role drift blocks certification |
| HR_ADMIN | broad legacy HR | leave/attendance/PIMS legacy authority | scope inconsistent |
| FIN_MAKER_CPF / FIN_ADMIN_CPF | CPF maker/checker | CPF checker financial actions | legacy role drift blocks certification |
| FIN_MAKER_DISB / FIN_ADMIN_DISB | disbursement maker/checker | authorize/pay/reverse checker only | controller evidence PASS |
| FIN_ADMIN | general finance label | none from V94 grants | code/name mismatch |
| JCIECCS_MAKER / JCIECCS_ADMIN | co-op maker/checker | admin checker functions | migration coverage partial |
| IT_MAKER_STORE / IT_ADMIN_STORE | store | none proved | Store module not implemented |
| SYSTEM_ADMIN | technical administration | user/role management only | no implicit business approval |

## 10. Frontend guard audit

`ProtectedRoute` waits for `/auth/me`, redirects unauthenticated visitors to `/login`, then evaluates optional role and permission requirements. `AuthContext.hasRole` now merges JWT-decoded roles with authoritative `/auth/me` roles; permissions come from `/auth/me`. Sidebar visibility uses `navEntriesForRoles` and optional permissions.

Findings: (1) routes are often guarded by legacy role arrays; (2) navigation may be permission-gated while the route additionally requires a role; (3) PIMS Workspace is `HR_ADMIN` role-only although personnel-change APIs are permission/scope based. This is **FRONTEND MENU ACCESS CONTROL = PARTIAL**, **FRONTEND ROUTE ACCESS CONTROL = PARTIAL**, **FRONTEND ACTION ACCESS CONTROL = PARTIAL**.

## 11. Backend, direct-route, and API authorization audit

Newer controllers enforce permissions server-side. Examples: user administration (`USER_*`), personnel change queues (`PERSONNEL_CHANGE_*` and target scope), leave reconciliation (permission plus target scope), late penalties/condonation (permission plus scope), and supplementary disbursement (`DISBURSEMENT_*`). The backend correctly rejects no-token `/api/auth/me` with 401.

No direct-route/API matrix using real or shared users was run. The following are therefore **not executed**, not passed: valid token without permission → 403; wrong OFFICE scope → 403; correct authority → success; maker attempting checker action → reject; SYSTEM_ADMIN without business permission → reject. This preserves the explicit no-write requirement.

**BACKEND API AUTHORIZATION = PARTIAL.** Legacy endpoints using obsolete role strings are the primary reason it is not PASS.

## 12. BOLA / IDOR, mass assignment, and identity findings

`RbacSecurity` uses authenticated `employee_id` and target employee identity for its scoped permission APIs. Several personnel change controllers explicitly resolve request employee IDs and deny out-of-scope access. Leave/station controllers combine self/assignee checks. This is strong positive source evidence.

However, a complete BOLA test requires at least two isolated employees in different OFFICE scopes. It was not executed. Legacy controllers accepting identifiers may use legacy role shortcuts. **BOLA / IDOR PROTECTION = PARTIAL.**

No endpoint was changed or mass-assignment test payload sent. DTO review was not exhaustive; protected fields in all mutation DTOs remain **UNRESOLVED** pending a separate Testcontainers test pass.

## 13. Maker/checker, SYSTEM_ADMIN, and role-assignment governance

Maker/checker splits are explicitly seeded for personnel, attendance periods, leave policy/reconciliation, payroll, CPF, disbursement and JCIECCS. The supplementary disbursement controller separates maker `DISBURSEMENT_PREPARE` from checker `DISBURSEMENT_AUTHORIZE/REVERSE`.

Same-person prevention was not found as a universal reusable invariant across all workflows. It must be verified per workflow before certification. **MAKER/CHECKER = PARTIAL.**

`SYSTEM_ADMIN` is seeded with user/technical/audit permissions and expressly lacks leave, personnel, payroll, CPF, disbursement, and JCIECCS business permissions. No implicit SYSTEM_ADMIN business bypass was found in the newer permission paths. **SYSTEM_ADMIN BUSINESS-AUTHORITY ISOLATION = PASS.** Legacy `SUPER_ADMIN` references should nevertheless be removed/reconciled because `SUPER_ADMIN` is not an actual V94 role.

`USER_ROLE_ASSIGN` is guarded by `AdminUserRoleController` at class level. The service blocks self-assignment/self-revocation and protects the last SYSTEM_ADMIN. Assignments are append-audited. A single technical role can assign business roles/scopes; no maker/checker is implemented. **USER_ROLE_ASSIGN GOVERNANCE = PARTIAL** — business approval of this delegated authority is required.

## 14. Audit trail and dead/drift findings

Audit infrastructure exists and role assignment/onboarding record audit events. It was not proven that every privileged action emits a consistent actor, target, timestamp, business reference, and before/after record. **AUDIT TRAIL = PARTIAL.**

Dead/drift findings:

1. Canonical `FIN_ADMIN` has no V94 permission grants, while legacy source expects `FINANCE_ADMIN` — **CRITICAL**.
2. Payroll uses canonical bill permissions but legacy `BILL_SUPERVISOR` / `FINANCE_ADMIN` guards — **CRITICAL**.
3. CPF uses canonical CPF roles/permissions and legacy `CPF_ADMIN` / `COOP_ADMIN` guards — **CRITICAL**.
4. PIMS personnel permission queues are not consistently discoverable/routable for `HR_MAKER_PERS` / `HR_ADMIN_PERS` — **HIGH**.
5. Legacy HR_ADMIN routes can bypass centralized target scope checks — **HIGH**.
6. REGION scope is intentionally inert, requiring organization-model confirmation — **HIGH governance** (fail-closed, not escalation).
7. Universal maker/checker actor separation and BOLA tests are not certified — **MEDIUM**.

## 15. Required remediation and business confirmations

1. Reconcile legacy role names to the canonical role catalogue endpoint-by-endpoint; migrate protected business APIs to DB permission and target-scope guards. Do not add aliases that grant authority without evidence.
2. Define and test a single frontend access policy: route/menu/action must use the same DB-backed permission model as each API, with roles retained only where intentionally legacy during migration.
3. Add isolated PostgreSQL 16 Testcontainers tests for no-token, no-permission, wrong-scope, correct-scope, BOLA, maker/checker, and SYSTEM_ADMIN-no-business-authority cases.
4. Obtain business confirmation for: whether a single SYSTEM_ADMIN may assign every business role/scope without maker/checker; the future Region organization model; and exact same-person restrictions for each financial workflow.

## 16. Test evidence and safety confirmation

| Test / check | Result |
|---|---|
| Backend health | 200 PASS |
| `/api/auth/me` without token | 401 PASS |
| Frontend AuthContext regression tests | previously passed (3 focused tests) |
| Shared `jcihrms` writes | ZERO |
| Employee 2801 writes | ZERO |
| Testcontainers authorization matrix | NOT RUN — no test fixture change authorized during audit |

## 17. Required final status

JWT AUTHENTICATION = PASS (no-token rejection and running resource server verified; full live role journey not re-executed)  
ROLE INVENTORY = COMPLETE  
PERMISSION INVENTORY = INCOMPLETE  
MODULE INVENTORY = COMPLETE  
PAGE/ROUTE INVENTORY = INCOMPLETE  
FRONTEND MENU ACCESS CONTROL = PARTIAL  
FRONTEND ROUTE ACCESS CONTROL = PARTIAL  
FRONTEND ACTION ACCESS CONTROL = PARTIAL  
BACKEND API AUTHORIZATION = PARTIAL  
DATA SCOPE ENFORCEMENT = PARTIAL  
SELF SCOPE = PASS  
OFFICE SCOPE = PASS  
REGION SCOPE = UNRESOLVED_FAIL_CLOSED  
HO SCOPE = PASS  
ALL_JCI SCOPE = PASS  
BOLA / IDOR PROTECTION = PARTIAL  
MAKER/CHECKER = PARTIAL  
SYSTEM_ADMIN BUSINESS-AUTHORITY ISOLATION = PASS  
USER_ROLE_ASSIGN GOVERNANCE = PARTIAL  
AUDIT TRAIL = PARTIAL  
FRONTEND/BACKEND PERMISSION CONSISTENCY = FAIL  
CRITICAL FINDINGS = 3  
HIGH FINDINGS = 3  
MEDIUM FINDINGS = 2  
LOW FINDINGS = 0  
SHARED JCIHRMS AUTOMATED WRITES = ZERO  
EMPLOYEE 2801 AUTOMATED WRITES = ZERO  
COMMIT = NOT PERFORMED  
PUSH = NOT PERFORMED  
DEPLOYMENT = NOT PERFORMED

**JCI HRMS ROLE-WISE ACCESS CONTROL = CRITICAL_REMEDIATION_REQUIRED**

This audit stops here. PIMS Phase 2B-2 was not started.
