# JCI HRMS Role × Access Matrix

## Management summary

| Measure | Result |
|---|---:|
| TOTAL ROLES | 18 |
| TOTAL MODULES | 10 |
| TOTAL PAGES/FUNCTIONS AUDITED | 43 action families |
| TOTAL PROTECTED ACTIONS AUDITED | 67 |
| FULLY CORRECT ROLE ACCESS | 0 |
| PARTIALLY CORRECT ROLE ACCESS | 18 |
| ROLE ACCESS WITH CRITICAL DEFECT | 6 |
| CRITICAL FINDINGS | 3 |
| HIGH FINDINGS | 5 |
| MEDIUM FINDINGS | 4 |
| LOW FINDINGS | 0 |

**Audit basis and limitation.** This is a source audit of the current repository, not an assertion about a particular user's assignments. A `✓` below means that the relevant backend guard is present and the permission is granted by the current Flyway role seed. `—` means no matching grant/guard was found. `UNKNOWN` is used where a legacy controller guard cannot be reconciled to the current database role catalogue. Scope is the assignment scope enforced by `RbacSecurity`; it is not inferred from a role name.

**Update 2026-10-25 (V270, office-access scope enforcement):** `REGION` is no longer inert. `ro_master` gained a `parent_ro_id` column and a `SUBORDINATE_OFFICE` office type, so an RO row is now "the region" for grouping purposes: `REGION` resolves to the caller's own RO (or its parent RO, if the caller is posted at a `SUBORDINATE_OFFICE`) plus every subordinate office sharing that RO. `OFFICE`/`REGION`/`HO` are all resolved **live** from the grantee's current place of posting on every check (`OfficeHierarchyResolver`), not from a value frozen at assignment time (`UserRoleAssignment.scope_value` is no longer read for any scope type). `REGION` still fails closed for an HO-posted or hierarchy-unresolvable (e.g. `WAREHOUSE`-posted, or fully unposted) caller — that is now a real, caller-posting-dependent outcome, not a blanket "always denies." See `docs/security/VAPT_READINESS_ASSESSMENT.md`'s VRA-H1 resolution note for the endpoints this was applied to (Payroll regional-summary, Employee directory/lookup, PAN/bank unmask) and what remains open (`PostManagementLookupController`'s HO semantics, 9 export-adjacent controllers).

**Evidence baseline:** `V94__rbac_core_schema.sql`, V102–V124 and V129 migrations; `RbacSecurity.java`; backend controller `@PreAuthorize` annotations; `frontend/src/App.tsx`; `frontend/src/components/layout/nav-config.ts`. Exact evidence pointers are in the CSV.

## Master role access matrix

| Role | Module | Page / function | View | Create | Edit | Submit | Withdraw | Scrutinize | Approve | Reject | Verify | Finalize | Reopen / revert | Run / process | Upload | Download | Export | Admin / configure | Data scope | Permission code(s) | Status |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| USER | ESS | Profile, attendance, leave, station leave | ✓ | N/A | PARTIAL | ✓ | ✓ | — | — | — | — | — | — | — | PARTIAL | PARTIAL | — | — | SELF | EMPLOYEE_SELF_VIEW; ATTENDANCE_SELF_PUNCH; ATTENDANCE_REGULARIZE; LEAVE_SELF_APPLY | PARTIAL |
| HR_MAKER_PERS | Personnel / ALMS | Personnel changes and leave governance preparation | ✓ | ✓ | ✓ | ✓ | N/A | — | — | — | ✓ evidence / prepare | — | — | ✓ | N/A | N/A | — | ASSIGNED_SCOPE | PERSONNEL_CHANGE_VIEW/PREPARE; LEAVE_POLICY_VIEW/PROPOSE; LEAVE_RECONCILIATION_VIEW/PREPARE; LEAVE_ACCRUAL_VIEW; LATE_CONDONATION_* | PARTIAL |
| HR_ADMIN_PERS | Personnel / ALMS | Personnel changes, leave/attendance checking | ✓ | PARTIAL | PARTIAL | N/A | N/A | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | N/A | ✓ reports | ✓ policy/rules | ASSIGNED_SCOPE | PERSONNEL_CHANGE_VIEW/APPROVE; LEAVE_POLICY_VIEW/APPROVE; LEAVE_RECONCILIATION_*; ATTENDANCE_*; LATE_CONDONATION_* | PARTIAL |
| HR_MAKER_EST | Establishment | Establishment maker workflow | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | — | — | — | — | — | — | — | N/A | N/A | — | — | ASSIGNED_SCOPE | No current role_permissions grant | NOT_IMPLEMENTED |
| HR_ADMIN_EST | Establishment | Establishment checker workflow | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | N/A | N/A | — | — | ASSIGNED_SCOPE | No current role_permissions grant | NOT_IMPLEMENTED |
| HR_MAKER_BILL | Payroll | Payroll batch preparation | ✓ | ✓ | ✓ | ✓ | — | — | — | — | — | — | — | ✓ compute | N/A | PARTIAL | — | ASSIGNED_SCOPE | PAYROLL_VIEW; PAYROLL_PREPARE | PARTIAL |
| HR_ADMIN_BILL | Payroll | Payroll batch finalisation/reversal | ✓ | — | — | — | — | ✓ | ✓ | — | — | ✓ | ✓ | — | N/A | PARTIAL | PARTIAL | — | ASSIGNED_SCOPE | PAYROLL_VIEW; PAYROLL_FINALIZE; PAYROLL_REVERSE | PARTIAL |
| HR_ADMIN | PIMS / ALMS | Legacy HR workspace, onboarding, employee administration, leave/attendance approval | ✓ | ✓ | ✓ | ✓ | PARTIAL | PARTIAL | ✓ | PARTIAL | PARTIAL | PARTIAL | PARTIAL | PARTIAL | PARTIAL | PARTIAL | ✓ | ASSIGNED_SCOPE / legacy guards often ignore scope | USER_*; EMPLOYEE_VIEW; ATTENDANCE_VIEW/APPROVE; LEAVE_APPROVE | PARTIAL — legacy role guards |
| FIN_MAKER_CPF | CPF | CPF member application/preparation | ✓ | ✓ | ✓ | ✓ | — | — | — | — | — | — | — | ✓ | N/A | PARTIAL | — | ASSIGNED_SCOPE | CPF_VIEW; CPF_PREPARE | PARTIAL |
| FIN_ADMIN_CPF | CPF | CPF sanction, disbursement, interest, settlement | ✓ | — | PARTIAL | — | — | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ reverse | ✓ interest | N/A | PARTIAL | PARTIAL | ASSIGNED_SCOPE | CPF_VIEW; CPF_SANCTION; CPF_DISBURSE; CPF_REJECT; CPF_INTEREST_*; CPF_SETTLEMENT_APPROVE | PARTIAL |
| FIN_MAKER_DISB | Disbursement | Supplementary disbursement payee preparation | ✓ | ✓ | ✓ verify payee | N/A | — | — | — | ✓ payee | — | — | ✓ | N/A | N/A | N/A | — | ASSIGNED_SCOPE | DISBURSEMENT_PREPARE | VERIFIED for controller actions |
| FIN_ADMIN_DISB | Disbursement | Supplementary disbursement authorization/payment/reversal | ✓ | — | — | — | — | ✓ | ✓ authorize/pay/fail | ✓ fail | ✓ | — | ✓ reverse | ✓ pay | N/A | N/A | — | ASSIGNED_SCOPE | DISBURSEMENT_AUTHORIZE; DISBURSEMENT_REVERSE | VERIFIED for controller actions |
| FIN_ADMIN | Finance / legacy payroll | General finance pages | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | ASSIGNED_SCOPE | No V94 role_permissions; legacy guards refer to FINANCE_ADMIN, not FIN_ADMIN | CRITICAL mismatch |
| JCIECCS_MAKER | JCIECCS | Co-op recovery/transaction preparation | ✓ | ✓ | ✓ | ✓ | — | — | — | — | — | — | — | ✓ | N/A | PARTIAL | — | ASSIGNED_SCOPE | JCIECCS_VIEW; JCIECCS_PREPARE | PARTIAL |
| JCIECCS_ADMIN | JCIECCS | Co-op approval, reversal, reconciliation, settlement | ✓ | — | PARTIAL | — | — | ✓ | ✓ | ✓ | ✓ | ✓ settlement | ✓ reverse | ✓ reconcile | N/A | PARTIAL | PARTIAL | ASSIGNED_SCOPE | JCIECCS_VIEW; JCIECCS_APPROVE; JCIECCS_REVERSE; JCIECCS_RECONCILE; JCIECCS_SETTLE | PARTIAL |
| IT_MAKER_STORE | Store | Store workflow | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | — | — | — | — | — | — | — | N/A | N/A | — | — | ASSIGNED_SCOPE | No current Store module / no role_permissions grant | NOT_IMPLEMENTED |
| IT_ADMIN_STORE | Store | Store workflow | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | N/A | N/A | — | — | ASSIGNED_SCOPE | No current Store module / no role_permissions grant | NOT_IMPLEMENTED |
| SYSTEM_ADMIN | Administration | Users, role/scope assignments, diagnostics and audit | ✓ | ✓ provision/invite | ✓ role assignment | ✓ invite | ✓ revoke invite | — | — | — | — | — | — | — | N/A | ✓ audit | ✓ diagnostics | ✓ user/role administration | ASSIGNED_SCOPE (typically ALL_JCI) | USER_*; SECURITY_DIAGNOSTICS_VIEW; AUDIT_VIEW; EMPLOYEE_VIEW | VERIFIED technical only |

### Role order / presence

| Requested role | Current implementation |
|---|---|
| USER | Present |
| HR_MAKER_PERS / HR_ADMIN_PERS | Present |
| HR_MAKER_EST / HR_ADMIN_EST | Present, no current grants |
| HR_MAKER_BILL / HR_ADMIN_BILL | Present |
| HR_ADMIN | Present |
| FIN_MAKER_CPF / FIN_ADMIN_CPF | Present |
| FIN_MAKER_DISB / FIN_ADMIN_DISB | Present |
| FIN_ADMIN | Present, no current grants |
| JCIECCS_MAKER / JCIECCS_ADMIN | Present |
| IT_MAKER_STORE / IT_ADMIN_STORE | Present, no current Store implementation |
| SYSTEM_ADMIN | Present |

`EMPLOYEE`, `SUPER_ADMIN`, `FINANCE_ADMIN`, `CPF_ADMIN`, `COOP_ADMIN`, and `BILL_SUPERVISOR` occur in legacy backend/frontend guards but are **NOT_PRESENT_IN_CURRENT_IMPLEMENTATION** as V94 database roles. This is an access-control reconciliation defect, not an additional role catalogue.

## Module summary matrix

| Role | ESS | PIMS | ALMS | Payroll | CPF | JCIECCS | Service Book | Establishment | Disbursement | Store | Reports | Administration | User/Role Management |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| USER | SELF | — | SELF | — | SELF | — | SELF | — | — | — | PARTIAL | — | — |
| HR_MAKER_PERS | — | LIMITED | MAKER | — | — | — | VIEW | — | — | — | LIMITED | — | — |
| HR_ADMIN_PERS | — | LIMITED | CHECKER | — | — | — | VIEW | — | — | — | LIMITED | LIMITED | — |
| HR_MAKER_EST | — | — | — | — | — | — | — | UNKNOWN | — | — | — | — | — |
| HR_ADMIN_EST | — | — | — | — | — | — | — | UNKNOWN | — | — | — | — | — |
| HR_MAKER_BILL | — | — | — | MAKER | — | — | — | — | — | — | PARTIAL | — | — |
| HR_ADMIN_BILL | — | — | — | CHECKER | — | — | — | — | — | — | PARTIAL | — | — |
| HR_ADMIN | LIMITED | FULL* | FULL* | UNKNOWN | UNKNOWN | UNKNOWN | LIMITED | UNKNOWN | — | — | LIMITED | LIMITED | LIMITED |
| FIN_MAKER_CPF | — | — | — | — | MAKER | — | — | — | — | — | PARTIAL | — | — |
| FIN_ADMIN_CPF | — | — | — | — | CHECKER | — | — | — | — | — | PARTIAL | — | — |
| FIN_MAKER_DISB | — | — | — | — | — | — | — | — | MAKER | — | — | — | — |
| FIN_ADMIN_DISB | — | — | — | — | — | — | — | — | CHECKER | — | — | — | — |
| FIN_ADMIN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN | UNKNOWN |
| JCIECCS_MAKER | — | — | — | — | — | MAKER | — | — | — | — | PARTIAL | — | — |
| JCIECCS_ADMIN | — | — | — | — | — | CHECKER | — | — | — | — | PARTIAL | — | — |
| IT_MAKER_STORE / IT_ADMIN_STORE | — | — | — | — | — | — | — | — | — | UNKNOWN | — | — | — |
| SYSTEM_ADMIN | — | — | — | — | — | — | — | — | — | — | LIMITED | FULL technical | FULL |

`*` Legacy `hasRole('HR_ADMIN')` guards often do not invoke `RbacSecurity.hasPermissionInScope`; thus business page scope is not consistently enforced.

## Page-level matrix

| Module | Page / function | Backend evidence | Frontend guard | Actual status |
|---|---|---|---|---|
| PIMS | `/pims`, employee directory, onboarding, posts, movements, reports | Multiple controllers use `hasRole('HR_ADMIN')` | `App.tsx` / `nav-config.ts`: HR_ADMIN | PARTIAL; broad legacy role gate, scope inconsistent |
| PIMS | Personal/qualification/family/bank change review | `*ChangeRequestAdminController`: `PERSONNEL_CHANGE_VIEW/APPROVE` except personal controller uses HR_ADMIN | PIMS menu HR_ADMIN; no personnel-specific workspace navigation verified | HIGH: menu/guard mismatch |
| ALMS | Self leave, RH, station leave, record card | `LEAVE_SELF_APPLY` or HR_ADMIN and self checks | ALL_STAFF | SELF verified |
| ALMS | Leave sanction workbench | `LEAVE_APPROVE` plus authority/self checks | HR_ADMIN + permission | PARTIAL: route role + permission coupling |
| ALMS | Attendance periods | `ATTENDANCE_PERIOD_*` permission guards | HR_ADMIN + permission | verified per action |
| ALMS | Late condonation / policy / reconciliation / accrual | named permission guards | permission-gated navigation | verified per action |
| Payroll | Payroll batches / run | legacy `HR_ADMIN`, `BILL_SUPERVISOR`, `FINANCE_ADMIN`, `SUPER_ADMIN` guards plus some permission actions | legacy roles | CRITICAL catalogue mismatch |
| CPF | CPF trust pages | frontend legacy `CPF_ADMIN` etc; controllers mixed legacy/permission | legacy roles | CRITICAL catalogue mismatch |
| JCIECCS | Co-op lifecycle | inspect current permission seed; live controller migration not conclusively complete | `JCIECCS_*` legacy role groups | PARTIAL |
| Service Book | Own timeline / personnel timeline | self or `SERVICE_BOOK_VIEW` in scope | ALL_STAFF for own; personnel navigation not separately verified | verified backend |
| Disbursement | Supplementary disbursement | `DISBURSEMENT_PREPARE/AUTHORIZE/REVERSE` | permission-gated | verified |
| Administration | User administration / roles | `USER_*`, especially `USER_ROLE_ASSIGN` | USER_VIEW navigation | verified backend; scope needs assignment review |

## Maker / checker matrix

| Module / workflow | Maker role | Maker actions | Checker role | Checker actions | Same person allowed? | Backend enforced? | Status |
|---|---|---|---|---|---|---|---|
| Personnel change requests | HR_MAKER_PERS | prepare, view | HR_ADMIN_PERS | view, approve/reject | UNKNOWN per workflow entity | permission enforced; same-actor rule not fully audited | PARTIAL |
| Leave policy governance | HR_MAKER_PERS | view, propose | HR_ADMIN_PERS | view, approve/reject | UNKNOWN | permission enforced | PARTIAL |
| Leave reconciliation | HR_MAKER_PERS | view, prepare | HR_ADMIN_PERS | view, verify, activate | UNKNOWN | permission enforced | PARTIAL |
| Late condonation monthly | HR_MAKER_PERS | prepare, submit | HR_ADMIN_PERS | review, return, forward, compile, post, close, report | Authority decision is functional-role based | permission enforced | PARTIAL |
| Attendance periods | HR_MAKER_PERS | view, prepare, reopen request | HR_ADMIN_PERS | view, prepare, finalise, reopen approve | UNKNOWN | permission enforced | PARTIAL |
| Payroll batches | HR_MAKER_BILL | view, prepare | HR_ADMIN_BILL | view, finalise, reverse | UNKNOWN | permissions seeded; legacy endpoint mapping remains | PARTIAL |
| CPF | FIN_MAKER_CPF | view, prepare | FIN_ADMIN_CPF | sanction, disburse, reject, interest, settlement | UNKNOWN | permission mapping present; endpoint migration incomplete | PARTIAL |
| Disbursement | FIN_MAKER_DISB | prepare/verify payee | FIN_ADMIN_DISB | authorize, pay, fail, reverse | separated by permissions | yes for supplementary controller | VERIFIED |
| JCIECCS | JCIECCS_MAKER | prepare | JCIECCS_ADMIN | approve, reverse, reconcile, settle | UNKNOWN | role/permission model present; full controller evidence incomplete | PARTIAL |
| Establishment / Store | HR_MAKER_EST / IT_MAKER_STORE | not implemented | HR_ADMIN_EST / IT_ADMIN_STORE | not implemented | N/A | no | NOT_IMPLEMENTED |

## USER / employee self-service matrix

| Function | View | Direct edit | Request change | Apply | Download | Dispute | Evidence / status |
|---|---|---|---|---|---|---|---|
| My Profile | ✓ own | PARTIAL | PARTIAL | N/A | — | — | `EMPLOYEE_SELF_VIEW`, profile/self-service controllers |
| Personal email/mobile | ✓ own | ✓ where self-service DTO permits | N/A | N/A | — | — | `ContactSelfServiceController`; backend review required field-by-field |
| Official email/mobile | ✓ own | — | PARTIAL | N/A | — | — | request flow; `UNKNOWN` for all fields |
| Present/permanent address | ✓ own | — | ✓ | N/A | — | — | personal particulars change workflow |
| Bank account | ✓ own | — | ✓ | N/A | — | ✓ where change request supports | bank self-service/change request controllers |
| Qualification | ✓ own | — | ✓ | N/A | — | — | qualification self-service/change request controllers |
| Family / nominee | ✓ own | — | ✓ | N/A | — | — | family/nominee self-service/change request controllers |
| Religion / language / disability / sports / ex-service | ✓ own | PARTIAL | PARTIAL | N/A | — | — | authenticated self-service/master endpoints; field coverage PARTIAL |
| Leave / RH / station leave | ✓ own | N/A | N/A | ✓ | — | — | `LEAVE_SELF_APPLY`, self guards |
| Attendance | ✓ own | N/A | regularize ✓ | ✓ punch | PARTIAL | — | `ATTENDANCE_SELF_PUNCH`, `ATTENDANCE_REGULARIZE` |
| CPF passbook / loan | PARTIAL | — | — | ✓ CPF application | PARTIAL | PARTIAL | passbook access mixed legacy role guards: PARTIAL |
| Salary slip / Form-16 | PARTIAL | N/A | N/A | N/A | ✓ where self controller permits | — | controller guards must be reconciled to V94 role catalogue |
| Service Book | ✓ own | — | change flows separate | N/A | PARTIAL | — | self security in `ServiceBookController` |

## SYSTEM_ADMIN matrix

| Area | Access | Evidence |
|---|---|---|
| Manage users, invitations and role/scope assignments | ✓ | `USER_VIEW`, `USER_PROVISION`, `USER_INVITE*`, `USER_ROLE_ASSIGN`; `AdminUserRoleController` |
| View security diagnostics and audit | ✓ | `SECURITY_DIAGNOSTICS_VIEW`, `AUDIT_VIEW` |
| Technical configuration | PARTIAL | no generic configuration permission/controller inventory proves full access |
| Approve PIMS requests | — | no `PERSONNEL_CHANGE_APPROVE`, `LEAVE_APPROVE` grant |
| Approve leave | — | no `LEAVE_APPROVE` grant |
| Finalize payroll | — | no `PAYROLL_FINALIZE` grant |
| Approve CPF | — | no `CPF_*` checker grant |
| Authorize disbursement | — | no `DISBURSEMENT_*` grant |
| Approve JCIECCS transactions | — | no `JCIECCS_*` checker grant |
| Approve Establishment actions | — | no current establishment permission grant |

## Role-wise summaries

### USER
Modules accessible: ESS self-service, self leave/attendance/CPF application and own Service Book. Data scope: SELF. Cannot administer users, approve business workflows, process payroll/CPF/disbursement/JCIECCS. Backend permissions: `EMPLOYEE_SELF_VIEW`, `CPF_APPLY_SELF`, `ATTENDANCE_SELF_PUNCH`, `ATTENDANCE_REGULARIZE`, `LEAVE_SELF_APPLY`.

### HR_MAKER_PERS
Accessible: personnel-change preparation and Personnel/ALMS maker functions. Can prepare/submit policy, reconciliation and monthly late-condonation work; may view Service Book and employee logs in assigned scope. Cannot approve/reject personnel changes. Security note: PIMS sidebar is HR_ADMIN-only despite personnel permissions.

### HR_ADMIN_PERS
Accessible: personnel-checker and ALMS governance functions in assigned scope: personnel-change approval, attendance period finalisation/reopen decision, policy/reconciliation approval/activation, late-condonation checking. Cannot access the complete legacy PIMS workspace merely by role. Security note: scope must be assigned; REGION fails closed.

### HR_MAKER_EST / HR_ADMIN_EST
Present roles but no current `role_permissions` grants or implemented establishment maker/checker pages were found. Status: NOT_IMPLEMENTED.

### HR_MAKER_BILL / HR_ADMIN_BILL
Maker has payroll view/prepare; checker has view/finalize/reverse. Exact live endpoint coverage is PARTIAL because legacy payroll routes reference non-canonical `BILL_SUPERVISOR`/`FINANCE_ADMIN` names.

### HR_ADMIN
Legacy broad HR administration: onboarding, PIMS, employee/attendance and leave authority. It has DB grants for user administration, employee view, attendance view/approval and leave approval. Many endpoints use only `hasRole('HR_ADMIN')`, so full scope enforcement is not demonstrably uniform.

### FIN_MAKER_CPF / FIN_ADMIN_CPF
Maker prepares CPF work; checker sanctions, disburses, rejects, runs/posts/reverses interest and approves settlements. Endpoint migration is partial; do not treat navigation as proof.

### FIN_MAKER_DISB / FIN_ADMIN_DISB
Maker prepares and verifies payees; checker authorizes, pays/fails and reverses supplementary disbursement. These controller actions are permission-enforced.

### FIN_ADMIN
Role exists but has no V94 permission grant. Legacy code uses a different name, `FINANCE_ADMIN`; therefore actual access is UNKNOWN and this is critical.

### JCIECCS_MAKER / JCIECCS_ADMIN
Maker prepares; checker approves, reverses, reconciles and settles. Role-permission grants exist, but all page/controller coverage has not migrated to the database permission model.

### IT_MAKER_STORE / IT_ADMIN_STORE
Roles exist but no Store permissions or Store module were found. Status: NOT_IMPLEMENTED.

### SYSTEM_ADMIN
Technical user/role/invitation/security/audit administration only. It is explicitly excluded from business financial, PIMS approval, leave approval, CPF, disbursement and JCIECCS authority.

## Access gap matrix

| Role | Module/page | Expected/apparent purpose | Current actual access | Problem | Severity | Remediation required |
|---|---|---|---|---|---|---|
| FIN_ADMIN | Finance/payroll | General finance administration | no canonical grants; legacy `FINANCE_ADMIN` guards | ROLE_CODE_MISMATCH | CRITICAL | reconcile/retire legacy names; migrate endpoints to DB permissions |
| HR_ADMIN_BILL / HR_MAKER_BILL | Payroll | maker/checker payroll | grants exist but legacy page/controller guards reference `BILL_SUPERVISOR`/`FINANCE_ADMIN` | MENU/ROUTE/API mismatch risk | CRITICAL | migrate payroll guards and frontend roles to canonical codes |
| FIN_ADMIN_CPF / FIN_MAKER_CPF | CPF | canonical CPF maker/checker | frontend/backend mixed canonical and legacy `CPF_ADMIN`/`COOP_ADMIN` | DEAD_PERMISSION / inaccessible canonical role risk | CRITICAL | endpoint-by-endpoint permission migration and tests |
| HR_ADMIN_PERS | PIMS Workspace | personnel checker | PIMS menu/route is HR_ADMIN only | MENU_HIDDEN_BUT_PERMISSION_ROLE_EXISTS | HIGH | expose only permission-backed personnel pages; do not grant full PIMS by role name |
| HR_MAKER_PERS | Personnel change pages | preparation | permission exists; navigation not consistently personnel-specific | MISSING_FRONTEND_GUARD | HIGH | add permission-driven navigation and route protection |
| HR_ADMIN | PIMS/ALMS | HR authority within scope | **partially resolved 2026-10-25 (V270)**: Employee Directory list/detail/360/superannuation-preview, PAN/bank-account unmask, and the Payroll regional-summary report now route through `hasPermissionInScope`/`resolveScopedAccess` with live posting-based OFFICE/REGION/HO resolution. Other legacy PIMS/ALMS pages are unaffected and still WRONG_SCOPE | HIGH (narrowed) | remaining legacy guards still need the same treatment outside the 3 areas listed |
| (new, 2026-10-25) | Post Management | `RbacSecurity.hasPostManagementPermission` | `HO` scope here means "organisation-wide" (post data has no per-office partitioning), not "HO office only" — conflicts with the literal `HO` meaning now enforced everywhere else (V270). Deliberately left unchanged; an `HO`-scoped post-management grantee who isn't personally HO-posted now fails the new cross-cutting HO-fitness guard for every *other* HO-scoped permission even though this one is unaffected | MEDIUM (new, flagged) | business decision needed: keep post-management's HO-as-org-wide meaning (document explicitly) or re-scope it; also run the VRA-H1 pre-deployment audit for existing HO-scoped post-management grants |
| All scoped roles | REGION | regional scope | **resolved 2026-10-25 (V270)** — now real: caller's own RO (or parent RO if subordinate-office-posted) + its subordinate offices; still fails closed for HO-posted/hierarchy-unresolvable callers | — | RESOLVED | see VAPT_READINESS_ASSESSMENT.md VRA-H1 |
| Payroll/CPF/JCIECCS | maker/checker | segregation | same-person rules not demonstrably audited in every workflow | MAKER_CAN_APPROVE_OWN_ACTION unknown | MEDIUM | add explicit actor-separation guards and regression tests |
| Legacy pages | frontend | routes correspond to backend | frontend type union omits canonical roles such as HR_ADMIN_PERS | MISSING_FRONTEND_GUARD / visibility mismatch | MEDIUM | use DB `me.roles` and permission guards consistently |
| SYSTEM_ADMIN | technical vs business | no business authority | legacy `SUPER_ADMIN` guards remain in source | SYSTEM_ADMIN_BUSINESS_BYPASS not proved, but legacy-admin risk | MEDIUM | remove/replace legacy super-admin assumptions |

## Final audit result

| Check | Result |
|---|---|
| ROLE ACCESS MATRIX | INCOMPLETE — all canonical roles covered; not every legacy controller action is reconciled |
| ROLE-PERMISSION MAPPING | PARTIAL |
| MODULE ACCESS | PARTIAL |
| PAGE ACCESS | PARTIAL |
| ACTION ACCESS | PARTIAL |
| DATA SCOPE | PARTIAL |
| MAKER/CHECKER | PARTIAL |
| FRONTEND ACCESS CONTROL | PARTIAL |
| BACKEND ACCESS CONTROL | PARTIAL |

**JCI HRMS ROLE-WISE ACCESS CONTROL = CRITICAL_REMEDIATION_REQUIRED**

No application code, database row, migration, role assignment, commit, push, or deployment was changed by this audit.
