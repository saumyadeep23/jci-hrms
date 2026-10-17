# JCI HRMS — Complete PIMS User Manual

Version 2.0 | 5 October 2026 | Role-wise operational guide

For employees, Personnel makers and reviewers, HR approvers, executors and auditors.

This manual replaces the earlier short operating guide as the main PIMS reference. It follows the current application routes, Post Management action sequence and screen controls. It describes the source implementation, not a certification that every function is enabled or configured in the running environment. Permissions, record ownership, scope and status govern the actions available to each user.

## Contents

1. Operating principles and roles
2. Complete sequence of work
3. Function and access directory
4. PIMS workspace, directory and dashboards
5. Employee onboarding and drafts
6. Personal particulars, address and bank changes
7. Qualifications, family and nominees
8. Migrated-data verification and discrepancies
9. e-Personal File and configuration
10. Current e-Service Book
11. Masters and APAR interaction
12. Sanctioned strength and clubbed scales
13. Post creation, identity change and approvals
14. Post Register and legacy reconciliation
15. Reconciliation, holds and hierarchy health
16. Authority Management
17. Roster Mapping, Roster Register and Establishment
18. R&P Rules and eligibility
19. Seniority and representations
20. R&P case, assessment and panel
21. Promotion orders, reserves and execution
22. Movement requests, release and joining
23. Separation and vacancy release
24. Workforce planning, exceptions and analytics
25. Histories, audit and reporting
26. Recruitment, LTC and other integration boundaries
27. Worked end-to-end examples
28. Troubleshooting and handover checklists

## 1. Operating principles and roles

### 1.1 What is being managed?

| Record | Meaning | Do not confuse it with |
|---|---|---|
| Employee record | Identity, personal and service facts about a person | A sanctioned seat or approved posting |
| Sanctioned scale group | Approved number of posts shared across permitted scales/designations | An individual Post Master row |
| Post Master seat | An enduring individual post with identity, scope and status | Its current incumbent |
| Incumbency | Employee's dated assignment to a seat | Employee profile designation alone |
| R&P rule | Approved feeder-to-target policy and scope | Eligibility or promotion approval |
| Seniority version | Governed, dated and published ordering of employees | DOB sorting or employee-code sorting |
| Case/panel/order | Selection evidence, approved result and authorized implementation | Automatic occupancy on panel approval |

Use approved source orders and intended effective dates. Retain every request reference. Submission is not approval; approval is not necessarily execution, joining or final publication.

### 1.2 Role handoffs

| Actor | Work normally performed | Next actor |
|---|---|---|
| Employee | View own records; propose supported changes; represent against own seniority entry | Authorized Personnel reviewer |
| HR_MAKER_PERS | Prepare seniority, R&P cases and promotion orders where assigned | Personnel recorder/reviewer or final HR approver |
| HR_ADMIN_PERS | Submit post/strength/authority/movement requests; record R&P proceedings/scores; execute promotion orders; publish seniority where assigned | HR_ADMIN for independent approvals |
| HR_ADMIN | Approve establishment, panels, promotion orders and seniority where authorized | Authorized publisher/executor where separate |
| AUDITOR | Read permitted registers, evidence, histories and reports | Responsible business owner for correction |
| DIRECTOR / CMD | Use granted functions and configured post-based authority | Workflow-specific actor |
| Authorized system administrator | Maintain account/access configuration | Business roles retain their own approval responsibility |

These are business-role labels, not universal grants. Some older employee screens use HR-role access; newer governed functions use database-backed permissions and scoped assignments. Do not assume HR_ADMIN can perform every recording or execution action. Never share another user's account.

## 2. Complete sequence of work

| Stage | Work first | Handoff and completion evidence |
|---|---|---|
| 1 | Confirm authorized accounts, scope and master values | Intended functions accessible; no unnecessary approval grant |
| 2 | Onboard/verify employee and supporting documents | Valid employee identity and verified relevant domains |
| 3 | Establish sanctioned groups and headcount | Personnel submission → independent HR approval |
| 4 | Confirm top posts, reporting dependencies and authority bootstrap | Valid higher posts; no fictitious parent links |
| 5 | Create individual seats or govern identity changes | Post request → approval → Post Register |
| 6 | Map legacy posts and resolve holds | Approved group assignment and valid seat state |
| 7 | Configure hierarchy, authority and reservation roster | Diagnostics reviewed; correct authority holder and roster mapping |
| 8 | Record authorized incumbency/movements | Approved/effective movement and consistent source/target history |
| 9 | Configure R&P paths and publish authoritative seniority | Applicable approved rule and final-published seniority |
| 10 | Check eligibility, freeze case, record selection and approve panel | Frozen evidence and valid panel; no direct post change |
| 11 | Approve and execute promotion order | Independent actors; movement, reservation and timeline reconcile |
| 12 | Effect separation when due | Incumbency ends; existing seat remains and becomes available as permitted |
| 13 | Review forecasts, exceptions and reports | Date/scope/basis recorded; anomalies assigned to an owner |

This is a dependency sequence, not a requirement to recreate valid existing records. Employee maintenance continues alongside establishment work.

## 3. Function and access directory

Routes below are browser paths. A missing sidebar link does not prove a function is absent; some functions have routes but incomplete navigation. Do not use a direct route to evade access checks.

| Function | Browser route | Principal access requirement |
|---|---|---|
| PIMS Workspace | `/pims` | Authorized HR role |
| Employee Directory | `/employees` | Authorized HR role |
| New Onboarding / Drafts | `/onboarding/new`, `/onboarding/drafts` | Authorized HR role |
| Personal particulars review | `/admin/personal-particulars/change-requests` | Authorized HR role |
| Bank account review | `/admin/bank-account/change-requests` | `PERSONNEL_CHANGE_VIEW` |
| Qualification / family review | `/admin/qualifications/change-requests`, `/admin/family-nominees/change-requests` | `PERSONNEL_CHANGE_VIEW` |
| Own particulars / qualifications / family | `/ess/personal-particulars`, `/ess/qualifications`, `/ess/family-nominees` | Authenticated, linked employee; domain rules |
| Own profile, bank/address request entry | `/profile` | Authenticated linked employee; available domain actions |
| Own data governance | `/ess/data-governance` | Authenticated own-employee context |
| Migrated Data Verification | `/admin/pims/data-verification` | `PIMS_DATA_VERIFY_VIEW` plus domain action rights |
| Own personal file | `/ess/personal-file` | Authenticated employee; document visibility rules |
| HR personal file | `/personal-file/:employeeId` | `PERSONAL_FILE_VIEW` and scope/visibility |
| ePF Configuration | `/admin/personal-file/configuration` | `PERSONAL_FILE_CONFIG_VIEW`; separate writes |
| e-Service Book | `/service-book` | Authenticated linked employee; current screen is own timeline |
| PIMS Masters / APAR Cycles | `/admin/masters`, `/apar-cycles` | Authorized HR roles; individual controls apply |
| PIMS Reporting Hub | `/reports/pims` | Authorized HR role |
| Post Dashboard / Register | `/pims/post-management`, `/pims/post-management/register` | `POST_MASTER_VIEW` or dashboard-specific allowed permissions |
| Sanctioned Strength | `/pims/post-management/sanctioned-strength` | `POST_ESTABLISHMENT_VIEW`, `SUBMIT`, `APPROVE` as applicable |
| Post Requests / Approvals | `/pims/post-management/requests`, `/pims/post-management/approvals` | `POST_REQUEST_SUBMIT/VIEW`, `POST_REQUEST_APPROVE` |
| Legacy Reconciliation | `/pims/post-management/legacy-reconciliation` | `POST_ESTABLISHMENT_VIEW`; request writes remain separately gated |
| Reconciliation & Holds | `/pims/post-management/reconciliation` | `POST_REQUEST_*`, `POST_FREEZE/UNFREEZE` as applicable |
| Authority / Hierarchy Health | `/pims/post-management/authority`, `/pims/post-management/hierarchy-health` | `POST_AUTHORITY_*`, `POST_REQUEST_VIEW` respectively |
| Roster Mapping / Register / Establishment | `/pims/post-management/roster-mapping`, `/pims/post-management/roster-register`, `/pims/post-management/establishment` | `POST_ROSTER_VIEW/SUBMIT/APPROVE` |
| R&P Rules / Eligibility | `/pims/post-management/rp-rules`, `/pims/post-management/rp-eligibility` | `POST_RP_VIEW/SUBMIT/APPROVE`; eligibility is read-only |
| Seniority Register | `/pims/post-management/seniority-registers` | `SENIORITY_*`; route entry also has its own permission guard |
| R&P Case Management | `/pims/post-management/rp-cases` | `POST_RP_CASE_VIEW`; create/record/approve are distinct |
| Promotion Orders | `/pims/post-management/promotion-orders` | `POST_RP_ORDER_VIEW/CREATE/APPROVE/EXECUTE` |
| Movement Requests | `/pims/post-management/movement-requests` | `POST_MOVEMENT_VIEW/SUBMIT/APPROVE` |
| Release, Joining & Payroll | `/admin/pims/movements` | Authorized HR role; movement-operation controls |
| Own Transfers | `/my-transfers` | Authenticated own-employee context |
| Separation | `/pims/post-management/separations` | `WORKFORCE_SEPARATION_VIEW/SUBMIT/APPROVE` |
| Incumbency / Posting History | `/pims/post-management/incumbency`, `/pims/post-management/incumbency-history` | `POST_MASTER_VIEW`, `POST_MOVEMENT_*` respectively |
| Audit / Post Reports | `/pims/post-management/audit`, `/pims/post-management/reports` | `POST_MASTER_VIEW/POST_REPORT_VIEW`, `POST_REPORT_VIEW` respectively |
| Existing Recruitment screen | `/pims/post-management/recruitment` | Recruitment permissions; currently outside new rollout scope |

Suffixes such as `SUBMIT` above mean the full permission prefix shown in that row. Exact user grants must be checked in the running application, not inferred from this table.

## 4. PIMS workspace, directory and dashboards

### Workspace and directory

1. Sign in under your own account and open PIMS Workspace.
2. Use the function finder/menu to choose employee, career, records, reporting or Post Management work.
3. In Employee Directory, search by employee code/name and confirm the correct person before opening details.
4. Review relevant identity, employment, family, qualification and service facts in available employee views.
5. Open the relevant governed workflow for a correction. A directory record is not a blanket authorization to edit verified data.

### Dashboard use

The PIMS summary gives the wider personnel view; Post Management provides detailed seat/capacity controls. Use business date and scope/group filters where offered. Follow the summary link to detailed figures and retain the same filters.

Do not add cards indiscriminately: sanctioned capacity, existing seats, workflow counts and forecast events have different meanings. An error banner means data may be unavailable; it does not mean a genuine zero balance.

## 5. Employee onboarding and drafts

**Purpose:** register approved employee facts. This is not applicant recruitment or selection.

1. Check Employee Directory and Drafts for an existing record before starting.
2. Open New Onboarding and complete the nine screen steps: Personal Details → Address → Banking → Qualifications → Past Service → Employment & Post → Family & Nominees → Company Accommodation → Review & Submit.
3. Select controlled master values rather than approximate free-text identities where the form requires a master.
4. Use **Save as Draft**; retain the draft code. The current wizard requires a saved draft before finalizing.
5. Resume through Drafts, correct validation errors and review the complete record.
6. Select **Submit & Complete Onboarding** when the source records and required fields are complete.
7. Confirm the resulting employee record. Separately confirm authorized Post Master assignment/incumbency; onboarding profile facts must not be mistaken for an approved seat movement.

Do not create a second employee merely because the first draft is incomplete. Unique statutory/account identifiers must belong to the correct employee.

## 6. Personal particulars, address and bank changes

### Employee/authorized maker

1. Open the applicable own-record or Personnel screen and compare current data with the source document.
2. Enter only the required proposed change, effective information and evidence.
3. Submit through the domain's change-request action and retain the reference.
4. Track the status; do not assume the authoritative value changed on submission.

### Personnel reviewer/approver

1. Open the corresponding review desk, not an unrelated generic employee edit.
2. Confirm subject, ownership, current/proposed values, evidence and permitted action.
3. Record the decision and remarks using that domain's available controls.
4. Verify the final employee value and associated change history.

### Own Profile: bank and permanent address

Open **My Profile** (`/profile`). Use **Request Bank Account Change** when offered; enter bank name/branch, account number, re-entered account number, IFSC and reason, then Submit request. The displayed warning is significant: salary-disbursement account does not change until Personnel approves.

For **Request Permanent Address Change**, enter the new address, mandatory reason and supporting address proof in the accepted PDF/JPEG/PNG format. Submit and track the request rather than assuming the original address changed. A duplicate pending request or invalid proof may prevent submission.

After review, reopen Profile and confirm the approved active bank/address facts. Preserve any separate recorded present/permanent address distinction.

Address corrections follow the supported particulars/domain workflow. For banking, distinguish pending proposed bank data from the approved active payroll account. Confirm the active account after approval before using it in payroll processing.

Domain statuses differ. A Returned option on an establishment request does not imply every particulars or bank screen has the same option.

## 7. Qualifications, family and nominees

### Qualifications

1. Employee opens the qualifications screen and checks existing entries.
2. Propose the supported addition/correction with institution, qualification, dates and required evidence.
3. Personnel opens Qualification Change Requests, reviews the actual proposal and decides using the permitted controls.
4. Confirm the authoritative qualification register and evidence references.

### Family and nominees

1. Review family-member identity, relationship and eligibility facts before proposing a change.
2. Enter the required nominee/category/share information where applicable and attach supporting evidence.
3. Submit the supported family/nominee request.
4. Personnel uses Family/Nominee Change Requests to review and decide.
5. Confirm the approved family/nominee record rather than relying on a pending proposal.

Do not use nominee records as proof that a person is eligible for every benefit. Benefit rules and their applicable dates remain separate.

## 8. Migrated-data verification and discrepancies

The workspace contains **Overview**, **Employee Verification**, **Document Digitisation**, **Daily Progress**, **Processing Statistics** and **Exceptions**.

1. Open Employee Verification and select the employee/domain.
2. Read the domain's current verification status and permitted actions.
3. Link digitized e-Personal File evidence where required and inspect the document.
4. Compare migrated values with the authoritative source. Record discrepancies rather than concealing them with unsupported edits.
5. Correct through the supported domain route and resolve outstanding exceptions.
6. Verify/lock only when evidence and domain requirements are complete.
7. Check the verifier, date and resulting locked status.

Overview and progress/statistics are monitoring tools, not verification approvals. A document being uploaded/digitized does not establish that its employee domain is verified. A locked baseline must be corrected through a governed route, not unlocked by ordinary editing.

Employees may use Own Data Governance to inspect available verification/correction information; this does not grant Personnel verification powers.

## 9. e-Personal File and configuration

### Employee/HR document use

1. Employee opens Own Personal File; authorized HR opens the selected employee's personal-file view.
2. Confirm employee code and document category/type.
3. Use the available upload/link, metadata, preview or download action only when authorized.
4. Enter correct source/reference information and use the supported version/replacement action where offered.
5. Link the correct document to the verification or change request requiring evidence.
6. Confirm the document reference and visibility. Do not upload another person's document to resolve a validation error.

Metadata access, preview and download are separate controls. Technical administrator status is not unrestricted access to sensitive personnel documents.

### Configuration administrator

Use ePF Configuration to maintain the displayed taxonomy/document types, visibility rules and retention configuration under the specific write permissions. Visibility differentiates actor classes such as self, HR in scope, business in scope and technical administrator. Missing visibility configuration must not be treated as consent to disclose a file.

Retention configuration is not permission to delete a service record manually. Use only the implemented governed actions.

## 10. Current e-Service Book

The current `/service-book` screen is the signed-in employee's chronological career event timeline, using the linked employee identity.

1. Open e-Service Book and inspect events by date/type.
2. Review narrative, order reference, department/designation/pay facts and source trace where present.
3. Distinguish migrated events from subsequently generated events.
4. Report a discrepancy with employee code, event/date and source order; correct the originating domain through its workflow.

This screen does not provide complete physical Service Book replication, universal HR employee selection, full-book certification or a complete LTC reimbursement account. e-Personal File stores evidence; e-Service Book displays service events. They are related but not interchangeable.

## 11. Masters and APAR interaction

### PIMS Masters

Authorized users maintain controlled departments, designations, scales and organisational references in the master console. Before a post/group request, confirm the required value exists and is appropriate. Request form dropdown access is read-only and does not confer master administration rights.

Do not create duplicate masters because an expected choice is missing. Escalate a genuine missing/incorrect master to its authorized owner.

### APAR

APAR Cycles provides the existing HR cycle-management interface; employees use their APAR self-service screen. Post reporting/administrative/accepting links supply governed role relationships where integrated, but setting a link is not equivalent to completing an APAR stage.

Confirm the current role holder and applicable routing in the actual APAR cycle. Historical/frozen routes must not be rewritten merely because a post holder later changes. Detailed performance appraisal operation remains the APAR module's own workflow.

## 12. Sanctioned strength and clubbed scales

**Maker:** HR_ADMIN_PERS with `POST_ESTABLISHMENT_SUBMIT`. **Checker:** independent HR_ADMIN with `POST_ESTABLISHMENT_APPROVE`.

1. Open Sanctioned Strength and inspect Approved Groups and pending Requests.
2. Click **New sanctioned group**.
3. Enter group code/title, cadre, sanctioned number of posts, effective date and sanction order/reference.
4. Choose organisation-wide, Department, Regional Office or DPC scope as supported. The group form selects one scope type, not several competing scope locations.
5. Select one or several permitted scales; add complete permitted designation/scale combinations.
6. Enter remarks and select **Submit for approval**.
7. Retain the generated reference. The submitted request appears in Requests; it is not yet an approved group.
8. Checker selects Approve, Return or Reject and records required remarks. Self-approval remains prohibited by the backend.
9. Confirm the group and headcount appear under Approved Groups after approval.

Example: sanctioned IT E1+E2 = 2 means two total posts across the permitted combinations, not two at each scale. There is no separate count per designation/scale combination under the agreed clubbing model.

Returned requests show the reason and a Resubmit action. The current page has no returned-field editor or general amendment form: when actual corrections are required, obtain the supported request-edit interface from the application owner; do not resubmit unchanged incorrect data or edit the database.

## 13. Post creation, identity change and approvals

### Prepare

Have the sanction/reference, effective date, approved group or legitimate unmapped reason, department/designation/grade and reporting-post references ready. Confirm higher posts first so dependent posts can select valid parents.

### Maker

1. Open Post Requests → **+ New Request**.
2. Choose New Post Creation or Identity Change.
3. For Identity Change, select the existing target seat. Do not create a duplicate permanent seat.
4. Enter proposed identity and business effective information.
5. Choose the sanctioned group, or supported explicit unmapped reason plus justification.
6. Select Operational Reporting Post and optional Administrative Reporting/Accepting Authority posts.
7. Submit and hand the reference to the checker.

### Checker

1. Open Approvals and review the request, evidence, proposed identity, capacity and reporting links.
2. Inspect hierarchy diagnostics/impact preview where applicable.
3. Decide using available controls; retain the recorded decision reference.
4. Confirm the approved post/version in Post Register and Audit Trail.

### Reporting rules

Operational Reporting is mandatory for normal posts. Head of Organisation is the terminus and must have no higher parent. Multiple subordinate posts can report to one higher post; reporting/reviewing/accepting may use the same higher post where permitted. Self-links and cycles are invalid. Choose a post; displayed employee details describe its current incumbent, not permanent person-based routing.

For initial Head of Organisation bootstrap, use the supported top-post setup path. The inspected new-post form may require operational reporting even when the backend allows the first-HoO exception. If blocked, report the setup gap; do not invent a parent.

## 14. Post Register and legacy reconciliation

### Post Register

Search/filter and verify seat code, identity, scope, status and incumbent details. A post's business code and internal identifiers are not employee identifiers. An occupied seat can change incumbent without deleting the seat.

### Legacy Reconciliation

1. Identify active unmapped posts and inspect original sanction/current identity.
2. Decide the valid group/effective date or legitimate unmapped reason.
3. Use the governed mapping/identity-change request route offered by the application.
4. Obtain independent approval.
5. Verify the effective group assignment and capacity diagnostics.

Dashboard selection does not directly approve a mapping. Preserve history; one seat must not resolve to overlapping group assignments for the same business date.

## 15. Reconciliation, holds and hierarchy health

### Reconciliation & Holds

Inspect mismatches, frozen seats and existing holds. Authorized makers create/submit reconciliation or clearance requests; authorized checkers review them through the appropriate queue. Freeze/unfreeze is separately permission-controlled.

Do not make an occupied, abolished, frozen or promotion-reserved seat available by manually changing its status. Resolve the owning workflow and record the source evidence.

### Hierarchy Health

Review issues such as missing operational parent, cycle, self-reference, Head of Organisation parent and inactive/abolished/vacant target. Open the pending request preview to compare current/proposed links, descendants and routing warnings.

Diagnostics are read-only. Correct through a governed post request; they do not repair links, change incumbency or rewrite historical routing by themselves.

## 16. Authority Management

1. Maker selects New Request and the authority type: Head of Organisation, Director, HOD, Regional Manager or DPC Manager.
2. Select the authoritative post, applicable scope, effective date, source order and precedence where applicable.
3. Submit for independent approval.
4. Checker reviews and decides.
5. Inspect the resolved post/current eligible incumbent and any vacancy/ambiguity diagnostic.

Authority configuration and reporting hierarchy are different. Selecting a reporting parent does not configure that parent as HOD/Director. An approved authority can still be vacant. Ambiguous resolution must be corrected, not manually substituted with a convenient officer.

Resolve routing failures before relying on leave/attendance/APAR decisions. Any implemented hierarchy fallback is workflow-specific; do not assume every authority gap uses the same fallback.

## 17. Roster Mapping, Roster Register and Establishment

1. Confirm valid post identity, cadre and sanctioned-group information.
2. Authorized roster maker opens Roster Mapping, selects the correct post and enters the approved roster/category/order facts requested by the form.
3. Submit for authorized independent review/approval.
4. Verify the approved mapping in Roster Register.
5. Inspect Establishment for the category/occupancy summary based on approved mappings.

Establishment is a roster-based summary, not the same calculation as sanctioned scale-group capacity. Unmapped posts may be excluded from its summary. A zero roster summary can coexist with created posts or sanctioned groups; check the basis and approved mappings before reporting an error.

## 18. R&P Rules and eligibility

### Rule preparation

Rule maker: authorized HR_ADMIN_PERS with `POST_RP_SUBMIT`; checker: HR_ADMIN with `POST_RP_APPROVE`.

Prepare exact feeder/target groups and grades, applicable cadre, promotion method, policy source, effective dates and organisational scope. Clubbing does not automatically authorize advancement within a group.

The backend supports CREATE_RULE, AMEND_RULE, ACTIVATE_RULE and DEACTIVATE_RULE. The inspected R&P Rules page exposes register, request decisions and preview but **does not expose a new-rule/amendment entry form**. Obtain the supported authorized entry interface from the application owner when required; do not use manual SQL.

### Checker/request management

Open Requests, inspect the complete proposed path/scope/date/source and use Approve, Return or Reject as authorized. The maker may use supported resubmit/withdraw actions; a displayed Resubmit button is not evidence of an available field editor.

Only approved rules participate in active overlap checks. Amendments create successor effective versions and retain predecessor history. Concurrent distinct scoped paths are not interchangeable.

### Eligibility & Vacancy / preview

1. Select the intended business date, feeder/target and exact applicable scope.
2. Confirm substantive feeder incumbency and feeder grade from authoritative post facts.
3. Review the matched approved path, permitted target grade and capacity result.
4. Resolve explicit no-rule, scope, grade, missing-fact, capacity or ambiguity reasons before case preparation.
5. Retain the date/scope/result reference for the case handoff.

Blank scope means organisation-wide, not wildcard fallback. Employee department/designation alone cannot establish eligibility. Future rules/assignments must not be used early. Cross-cadre paths remain blocked under the agreed policy.

Examples: E0→E1 needs that explicit path; E1/E2 clubbing does not permit E0→E2. Two occupied E1 seats in an E1+E2 group may be considered for E1→E2 under an explicit approved in-situ rule; do not create two extra seats merely to express grade advancement.

## 19. Seniority and representations

1. HR_MAKER_PERS prepares the authorised seniority unit/register and draft entries.
2. Record regular appointment/promotion date, approved selection order/feeder rank and supporting evidence.
3. HR_ADMIN_PERS reviews and publishes the provisional list.
4. Employees inspect their own entry and submit representations within the configured window.
5. HR_ADMIN_PERS examines/decides representations and closes them through the supported lifecycle.
6. HR_ADMIN independently approves/finalises.
7. HR_ADMIN_PERS publishes the final approved version. Publication is not an opportunity to edit the approved list.
8. Verify final version, cut-off applicability and authoritative availability to R&P cases.

Seniority is organisation-wide for the approved common cadre/grade/unit unless an express rule establishes a separate unit. Location or a particular DPC does not automatically divide it. Appointment to the regular grade and authorised ordering govern; vacancy date, ad-hoc service, DOB or employee number do not become substitute rules.

Use `SENIORITY_PREPARE`, `SENIORITY_PUBLISH_PROVISIONAL`, `SENIORITY_DECIDE_REPRESENTATION`, `SENIORITY_FINAL_APPROVE` and `SENIORITY_EXTEND` according to the action. Only the competent authority may extend/reopen with recorded order/reason. Published corrections require controlled revision and retained historical versions.

## 20. R&P case, assessment and panel

1. HR_MAKER_PERS creates case/scope/cut-off and identifies a compatible authoritative seniority version.
2. Inspect vacancies/capacity and resolve blockers before freezing.
3. Freeze the supported vacancy snapshot and enlist candidates using authoritative seniority/eligibility.
4. Review zone/ranks/exclusions against the frozen evidence; do not add arbitrary employees outside the governed process.
5. HR_ADMIN_PERS records permitted proceedings and assessment scores/moderation with reasons.
6. Inspect exact-seat drift and candidate/seat allocation.
7. HR_ADMIN independently approves/locks the panel.
8. Verify main/reserve ranks, validity and audit evidence.

Where the non-executive assessment screen uses the implemented Written/APAR/Service model, weights are 50/30/20 with 50% aggregate and 40% component thresholds. Use the approved method for the case; do not invent a new formula during data entry.

Create, record and approve permissions are separate (`POST_RP_CASE_CREATE/RECORD/APPROVE`), with `VIEW` also required by the case route. DPC composition and sealed-cover matters are outside HRMS. Panel approval does not change Post Master or employee incumbency.

## 21. Promotion orders, reserves and execution

1. Authorized maker creates/submits the order from the approved panel entry and exact target.
2. Independent HR_ADMIN approves under `POST_RP_ORDER_APPROVE`.
3. A future-effective order may reserve its target as RESERVED_FOR_PROMOTION for that owning order; no early joining is implied.
4. HR_ADMIN_PERS executes when due under `POST_RP_ORDER_EXECUTE`, or the enabled deferred worker processes it.
5. Confirm source release, target incumbency, reservation consumption and order timeline/diagnostics.

Maker, approver and executor must satisfy the implemented independent-actor checks. Effective processing uses the IST business date. Retry is for an authorized recoverable failure after inspecting the cause and prior execution outcome, not a way to force an invalid target.

### Reserve draw

Use a true unconsumed reserve entry on an approved/unexpired panel, eligible exact target, mandatory reason and competent-authority evidence. Select a supported trigger: primary decline, forfeiture, medical-clearance failure, primary vacancy within panel validity or additional sanctioned vacancy. Backend policy/evidence checks still apply beyond filling the form.

Reserve draw creates a governed promotion order; it must still traverse the normal approval/execution lifecycle. It is not a direct posting. Review the immutable timeline, ownership and validity before cancellation, expiry or retry.

`DRIFTED_TARGET` means the selected target no longer satisfies the relevant frozen/approved facts or resolver checks. Investigate the exact target/order/case; do not bypass drift validation.

## 22. Movement requests, release and joining

1. Personnel opens Movement Requests → New Request and selects the proper movement type and employee.
2. Confirm the real source seat and eligible destination; use the appropriate substantive/acting/additional-charge/look-after assignment.
3. Submit with effective date, order reference/date and reason.
4. Authorized checker reviews the order and seat/employee facts and approves/rejects.
5. Use Activate only at the permitted effective stage where offered.
6. Use **Release, Joining & Payroll** for the existing approved movement's release, joining verification and payroll/LPC clearance actions.
7. Confirm Post Register and Posting/Incumbency History agree; inspect downstream processing diagnostics where present.

The operations screen is not a second route to create the same movement order. Own Transfers is an employee view, not HR approval access. LOOK_AFTER must not be assumed to confer the same authority eligibility as a substantive appointment.

Future approval is not completed release/joining. Do not directly alter payroll, historic leave or route snapshots to make a movement appear complete.

## 23. Separation and vacancy release

1. Authorized Personnel maker opens Separation and chooses Create Separation Draft.
2. Enter the correct **Employee ID**, **Post ID**, effective date, reason and evidence/reference. The current form uses identifiers; obtain verified IDs from authoritative records, not guesses.
3. Reasons supported: RETIREMENT, RESIGNATION, TERMINATION, DEATH and DEPUTATION_OUT.
4. Retain the request ID/number; load it under Manage Separation Request and Submit.
5. Independent HR approver loads/reviews and Approves.
6. When due/allowed, authorized approver uses **Effect (execute)**.
7. Confirm the linked movement reference, ended incumbency, same retained seat and vacancy state.
8. Load audit timeline and reconcile with posting history/planning.

Withdraw is offered for supported draft/submitted states. Do not assume separation has the same Return/Reject controls as another module. Do not delete the seat, create a replacement seat or repeat a generic release after the completed separation.

Pension/PF settlement, final payroll, no-dues and other finance actions are separate workflows, not automatic completion claims of this PIMS page.

## 24. Workforce planning, exceptions and analytics

### Read the position correctly

| Indicator | Interpretation |
|---|---|
| Sanctioned | Approved number for the selected group/date |
| Allocated/created seats | Seats associated with capacity, not employees |
| Occupied / vacant | Seat state on the reported basis; confirm historical support before interpreting an old date |
| Reserved | Owning promotion workflow's exclusive target hold |
| Unallocated capacity | Approved strength not yet assigned to a created seat; not an existing vacant post |
| Excess | Allocations/position exceeding approved capacity under the calculation's basis |
| Projected vacancy | Forecast event, not an actual already released vacancy |
| Pending requests/orders | Workflow activity, not additional physical seats |

### Forecasts

Use business date/date-range and group/scope filters. Retirement projection relies on recorded superannuation facts; separation projection uses approved separation requests. Inspect source evidence, boundary dates, deduplication and missing/conflicting seat diagnostics before planning action.

### Planning exceptions

1. Maker records finding reference, reason and evidence in the dashboard's exception panel.
2. Create/save the draft; submit through Submit/Resubmit.
3. Independent checker reviews and approves/returns/rejects with required remarks.
4. Maker corrects through Save edit where permitted and resubmits.
5. Inspect the immutable timeline and resulting status.

Use `WORKFORCE_PLANNING_VIEW` and the applicable `WORKFORCE_PLANNING_EXCEPTION_SUBMIT/APPROVE` permissions. The current panel is selected-record oriented; do not assume a complete exception inbox/list is present just because the endpoints exist.

An approved exception records a governance decision. It does not increase sanctioned strength, release a reservation, create a post or authorize promotion by itself.

### Integrated analytics

Use available cross-domain summaries/drill-downs for sanctioned strength, posts, vacancy and personnel workflows. Respect the displayed date/scope and data source. Reporting/anomaly diagnostics are read-only and must not be used as a write/repair route.

## 25. Histories, audit and reporting

### History and audit

Incumbency History shows occupancy; Posting History shows movement/assignment history; Post Audit Trail shows governed post changes and versions. Workflow timelines show decisions/events for that particular request/order. Follow the chain: source order → request → decision → effective event → resulting record/history.

### Post Reports

Use the authorized vacancy/frozen-seat/code-history/reconciliation report and export controls shown. Preserve filters and the report date/basis when sharing.

### PIMS Reporting Hub

| Tab | Use |
|---|---|
| Cadre Strength | Review employee/cadre reporting totals |
| Superannuation | Identify retirement due information from recorded dates |
| Reservation Roster | Review roster-oriented reporting |
| 4-Tier Manpower | Review organisational manpower breakdown |
| APAR Matrix | Review available appraisal reporting |
| Increment Due List | Identify due-service/pay reporting items; not automatic pay approval |
| Separated Staff | Review recorded separations |
| Deputed Staff | Review deputation reporting |
| Suspended Staff | Review suspension reporting |
| Ad-Hoc Builder | Construct only the supported authorized report/filter selections |

Reports do not enact corrections, approve increments or release seats. PIMS cadre totals and Post Management capacity totals can differ because their units/bases differ. Do not distribute sensitive personnel exports outside authorized recipients.

## 26. Recruitment, LTC and other integration boundaries

### Recruitment

Recruitment expansion is outside the currently agreed HRMS rollout scope. Existing authorized screen/code remains distinguishable from an instruction to commence recruitment. If used under separate approval, the existing requisition/appointment path is seat-linked and governed; it must not bypass capacity or post creation approval. Applicant tracking, interviews and recruitment-policy expansion are not PIMS operating steps in this manual.

### LTC and reimbursement

Open **PIMS Workspace → Leave Travel Concession → My LTC / Apply** to review recorded entitlement, save an application, submit to HR, edit returned corrections and view sanctions. HR uses **Scrutiny & Sanction** to take up scrutiny, return/recommend, and sanction/reject according to the persisted normal/conflict route. The action screens use `/pims/ltc/my` and `/pims/ltc/workbench`. See [LTC portal and workbench guide](LTC_PORTAL_AND_WORKBENCH.md) for the role-wise sequence. Existing LTC Register, Reports, Audit Trail and Government Rule Administration remain available. Reimbursement belongs to the bill section; approved TA/DA bill amount must be linked by LTC Sanction Reference, not independently treated as approved reimbursement in PIMS.

### Other modules

Leave/attendance use governed personnel/post facts where integrated; their application, sanction and attendance correction steps remain in their own modules. APAR progression, payroll calculation, loans, CEA, CPF and disciplinary proceedings are separate workflows. Full e-Service Book replication remains future work.

## 27. Worked end-to-end examples

### A. Set up two sanctioned IT posts in clubbed E1/E2

1. Confirm IT/designations/scales exist in masters.
2. Personnel submits IT E1+E2 with sanctioned number 2 and allowed combinations.
3. HR independently approves; verify Approved Groups.
4. Create/map individual seats within capacity and with valid reporting links; approve post requests.
5. Configure relevant authority/roster and inspect diagnostics.
6. Establish incumbency only through authorized movement/joining.
7. Verify capacity, register and incumbency agree. Do not count each permitted scale as two extra seats.

### B. Promote an employee

1. Verify substantive feeder seat/grade and service facts.
2. Confirm exact approved R&P path, dated capacity and scope.
3. Complete authoritative seniority publication and case freeze/enlistment.
4. Recorder enters proceedings/scores; independent approver locks the panel.
5. Maker submits promotion order; independent approver approves; separate authorized executor processes when due.
6. Verify source/target incumbency, ownership, order audit and downstream diagnostics. Case/panel approval alone is not a promotion posting.

### C. Correct a verified qualification

1. Employee/maker compares the register with evidence and proposes correction.
2. Personnel reviews in the qualification desk and decides under the domain rules.
3. Confirm the corrected register and source/audit evidence. Do not unlock the migrated baseline manually.

### D. Retire an employee and reuse the seat

1. Verify retirement date, substantive seat and order.
2. Create/submit separation draft; independent HR approval; effect when allowed.
3. Confirm ended incumbency and retained vacant seat.
4. Review forecast versus actual release and any reservation/hold before considering the seat for another authorized action.

## 28. Troubleshooting and handover checklists

| Problem | Correct response |
|---|---|
| Button/menu absent | Check current permission, active scope, maker ownership, status and actual screen availability |
| 403 | Ask access administrator to review the authorized assignment; do not share login |
| No approved groups | Authorized maker uses New sanctioned group; checker approval is still required |
| Returned request | Read remarks; correct using a supported editor before resubmitting |
| Zero Establishment totals | Check approved roster mappings; do not confuse with group capacity |
| Vacant/ambiguous authority | Review post-based authority and eligible incumbency before routing work |
| Frozen/occupied/reserved/abolished target | Resolve the owning seat/order workflow; no manual flag clearing |
| Missing seniority | Complete compatible final publication; drafts are not authoritative |
| DRIFTED_TARGET | Inspect exact frozen target versus current authoritative facts and order ownership |
| Locked employee domain | Use governed correction, not ordinary unlock/edit |
| Server error | Record action, request/employee/post references, IST time and exact error for IT |
| Unexpected dashboard figures | Compare date/scope, seat versus employee units, forecast versus actual and report basis |

### Maker handover

Check correct subject, scope, source order, evidence, effective date, no duplicate pending request and retained reference. Identify which actor must act next.

### Reviewer/approver handover

Check independent actor, permitted state, evidence/current-versus-proposed facts and diagnostics. Record decision remarks and confirm the resulting status/version.

### Executor/publisher handover

Check approval, due date/validity, exact target/ownership and earlier execution outcome. Verify the intended result and timeline, not only a success notification.

### Auditor/report user

Record basis/date/filters and reference chain. Raise anomalies with the responsible owner. Read-only access must never become a direct repair route.

## Document control and source reference

This revision was checked against application routes, PIMS navigation, current screen components and the existing role-based guide. It did not connect to or modify operational data. Screenshot/recording availability does not establish every screen's runtime behaviour.

Detailed establishment/R&P operating notes: [Role-based workflow companion](PIMS_ROLE_BASED_USER_MANUAL.md).

Technical references: [PIMS module reference](PIMS_MODULE_REFERENCE.md), [database dictionary](PIMS_DATABASE_DICTIONARY.md), [controller access inventory](PIMS_CONTROLLER_ACCESS.md), [dated permission-grant catalogue](PIMS_ROLE_PERMISSION_GRANTS.csv). These snapshots may predate later migrations; consult current application access for individual grants.
