# JCI HRMS — PIMS and Post Management user manual

Version 1.0 · 5 October 2026 · Role-based operating guide

The recreated comprehensive manual is [PIMS User Manual — Version 2.0](PIMS_USER_MANUAL.md). This earlier guide is retained as a workflow companion, not the current primary manual.

Audience: employees, Personnel makers/reviewers, HR approvers and auditors.

This guide explains **what to do first, who acts next, and how to confirm completion**. It is based on current screen/source definitions and the implemented PIMS releases. Permission and state determine the actions actually shown on your account. Where a function has no confirmed screen, this guide does not invent buttons.

The supplied screen recording was located, but video decoding was unavailable in this environment. Screen names and actions below were verified against frontend source instead; this is not a frame-by-frame transcription of the recording.

## 1. Read this first

There are three different things to manage:

| Item | Meaning | Example |
|---|---|---|
| Employee record | Facts about a person and their service | Qualification, bank details, regular appointment date |
| Sanctioned strength | Approved number of seats in a group | IT E1+E2: two sanctioned seats |
| Post and incumbency | An individual seat and who holds it | One IT seat occupied by a named employee |

An employee profile is not the authority for creating a seat. An approved seat is not automatically occupied. A sanctioned balance does not automatically create post-master rows.

Always use the approved order/evidence and intended business effective date. Record the generated request reference for follow-up. Successful submission is not approval, and approval may not be activation/joining.

## 2. Who does what

Role labels below are the system codes. Access requires an active assignment with the appropriate scope and permissions. A role name in a token or a job title alone does not grant authority.

| Role | Primary responsibilities | Must hand off to |
|---|---|---|
| Employee/self-service user | View own records; initiate available own-record change requests; own-entry seniority representations | Personnel review desk |
| HR_MAKER_PERS | Prepare governed employee changes, R&P cases, promotion orders and seniority drafts where authorized | HR_ADMIN_PERS or HR_ADMIN, depending on workflow |
| HR_ADMIN_PERS | Prepare/submit post, strength, authority and movement requests; review employee changes; record R&P results; execute promotion orders; publish seniority | HR_ADMIN for final establishment/case/seniority approvals |
| HR_ADMIN | Approve authorized post/strength/authority/movement, case/panel, promotion-order, separation and final seniority actions | Personnel executor/publisher where execution/publication is separate |
| AUDITOR | Inspect authorized registers, histories, evidence, reports and timelines | Raise observations; do not execute operational changes |
| DIRECTOR / CMD | View functions granted to the account; hold operational authority when configured against an eligible post | Authority-holder status is separate from application permission |
| SYSTEM_ADMIN | Technical/account administration under assigned permissions | Technical access does not imply HR verification or business approval authority |

**Do not use one account for the entire chain.** Where maker/checker separation applies, another authorized person must act. Promotion execution has further actor-separation controls; use distinct maker, approver and executor accounts.

### Permission quick map

| Function | Prepare/submit | Review/approve/execute | Read |
|---|---|---|---|
| Employee governed changes | PERSONNEL_CHANGE_PREPARE and applicable self-service permissions | PERSONNEL_CHANGE_APPROVE | PERSONNEL_CHANGE_VIEW |
| Migrated-data verification | Domain-specific permissions/actions returned by the verification workspace | Verify/lock only when the workspace authorizes it | PIMS_DATA_VERIFY_VIEW |
| Post requests | POST_REQUEST_SUBMIT | POST_REQUEST_APPROVE | POST_REQUEST_VIEW, POST_MASTER_VIEW |
| Sanctioned strength | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE | POST_ESTABLISHMENT_VIEW |
| Authority | POST_AUTHORITY_SUBMIT | POST_AUTHORITY_APPROVE | POST_AUTHORITY_VIEW |
| Movement | POST_MOVEMENT_SUBMIT | POST_MOVEMENT_APPROVE | POST_MOVEMENT_VIEW |
| R&P rules | POST_RP_SUBMIT | POST_RP_APPROVE | POST_RP_VIEW |
| R&P case | POST_RP_CASE_CREATE | POST_RP_CASE_RECORD / POST_RP_CASE_APPROVE | POST_RP_CASE_VIEW |
| Promotion order | POST_RP_ORDER_CREATE | POST_RP_ORDER_APPROVE / POST_RP_ORDER_EXECUTE | POST_RP_ORDER_VIEW |
| Separation | WORKFORCE_SEPARATION_SUBMIT | WORKFORCE_SEPARATION_APPROVE | WORKFORCE_SEPARATION_VIEW |
| Planning exception | WORKFORCE_PLANNING_EXCEPTION_SUBMIT | WORKFORCE_PLANNING_EXCEPTION_APPROVE | WORKFORCE_PLANNING_VIEW |
| Seniority | SENIORITY_PREPARE | PUBLISH_PROVISIONAL, DECIDE_REPRESENTATION, FINAL_APPROVE, EXTEND under SENIORITY_* | SENIORITY_VIEW |

This map is a navigation aid. Per-domain ownership, state and scope checks still apply. Use the [technical permission catalogue](PIMS_ROLE_PERMISSION_GRANTS.csv) for the full mapping; it is a dated snapshot, not a list of individual users.

## 3. Overall order of work

| Order | Work | Owner / handoff | Completion check |
|---|---|---|---|
| 1 | Confirm accounts, permissions, scopes and approved master values | Authorized administrators and HR | Each user can open only their intended functions |
| 2 | Verify employee identity/service facts and source documents | Personnel verification team | Relevant domains verified; defects recorded |
| 3 | Approve sanctioned groups, permitted grades/designations and strength | HR_ADMIN_PERS → HR_ADMIN | Approved capacity visible for effective date |
| 4 | Check/create parent posts and establish hierarchy/authority prerequisites | Personnel maker → HR approver | Parent posts exist; Head of Organisation identified correctly |
| 5 | Create/map remaining individual posts | Personnel maker → HR approver | Post Register shows correct seat/group/hierarchy |
| 6 | Establish substantive and other authorized incumbencies | Movement maker → approver/activation | Posting History and vacancy state agree |
| 7 | Configure remaining authority posts and roster, then inspect hierarchy health | Respective maker → checker | Resolution is unambiguous; diagnostics reviewed |
| 8 | Operate employee corrections and routine movements | Owning maker/checker teams | Approved history and effective result verified |
| 9 | Publish authoritative seniority and approved R&P rules | Seniority/rule role sequence | Compatible final-published seniority and effective rules available |
| 10 | Prepare cases/panels, issue and execute promotion orders | Case maker → recorder → approver → executor | New incumbency and audit/outbox evidence agree |
| 11 | Process separation when approved | Personnel maker → HR approver/effect action | Incumbency ended; same seat vacant |
| 12 | Review forecasts, exceptions and integrated analytics | HR and auditors | Stock/workflow figures interpreted with correct date/scope |

These are dependencies, not a requirement to finish every employee before any post can be configured. Existing valid records can be reused. Do not recreate masters merely to follow the numbering above.

## 4. Getting into the workspace

1. Sign in using your own authorized account.
2. Open **PIMS Workspace** for employee/personnel work or **Post Management** for establishment work.
3. Choose the function matching the task. Tabs are permission-dependent; not all roles see the same tabs.
4. Select the employee/post using the searchable selector. Verify code, title and scope, not only the person's name.
5. Check existing pending requests before creating another request.

If an authorized page has no tab, use the existing sidebar link/bookmarked route. Route existence and tab presence are not identical. Do not attempt a hidden approval by changing the browser address.

Useful existing routes:

| Function | Route |
|---|---|
| Post dashboard | /pims/post-management |
| Register / requests / approvals | /pims/post-management/register · /requests · /approvals |
| Strength / legacy mapping | /pims/post-management/sanctioned-strength · /legacy-reconciliation |
| Movement / authority / hierarchy | /pims/post-management/movement-requests · /authority · /hierarchy-health |
| R&P rules / eligibility / cases | /pims/post-management/rp-rules · /rp-eligibility · /rp-cases |
| Seniority / promotion orders | /pims/post-management/seniority-registers · /promotion-orders |
| Separation | /pims/post-management/separations |
| Employee verification | /admin/pims/data-verification |
| Own particulars / personal file / Service Book | /ess/personal-particulars · /ess/personal-file · /service-book |

Routes abbreviated in a cell after the first item share the `/pims/post-management` prefix.

## 5. Employee records: establish the baseline first

### 5.1 Personnel verification team

Open **Employee Directory** and confirm identity, employee code, status and intended organisational unit. Then open the **Data Verification** workspace for migrated data.

1. Filter the employee and domain requiring work.
2. Select **Start take-on** where available.
3. Review/correct fields while the domain is **In progress**.
4. Link the correct personal-file evidence; inspect the document rather than relying on its filename.
5. Resolve validation issues and confirm the verification declaration.
6. Select **Verify & permanently lock** only when evidence and data are correct.
7. Confirm the domain is **Verified & locked**, with verifier and date displayed.

This lock protects the verified baseline. Later corrections must follow the governed route shown for that domain. Ordinary editing is not an unlock process.

### 5.2 Employee change workflow

| Stage | Action | What changes |
|---|---|---|
| Employee/authorized maker | Open the appropriate particulars, qualification, family/nominee, address or bank workflow; enter proposed change and evidence | A proposed request; authoritative data should not be assumed changed |
| Personnel reviewer | Open the corresponding change-request desk; inspect current/proposed values, evidence and ownership | Decision recorded under applicable domain rules |
| Approval | Confirm effective result and verification status | Domain data updated according to its workflow |
| Rejection/return where supported | Read the reason, correct via the supported action or raise a fresh request | Do not bypass with a generic edit |

For bank changes, confirm the approved active payroll account after review. A newly entered pending account is not automatically the active account. For family/nominee and qualifications, complete the whole required register/evidence checks.

Do not assume every employee-domain workflow has the same status names or a Return button. Use the actions on that domain's screen.

## 6. Sanctioned groups and capacity

**Maker: HR_ADMIN_PERS. Checker: HR_ADMIN**, subject to the establishment permissions.

1. Open **Sanctioned Strength**.
2. Check whether the required group already exists for the correct cadre, department and organisational scope.
3. Click **New sanctioned group** (requires `POST_ESTABLISHMENT_SUBMIT`). Enter the group code/title, cadre, sanctioned number of posts, scope, effective date and sanction-order reference. Select the permitted scales and add the permitted designation/scale combinations.
4. Click **Submit for approval**. The request appears under **Requests**, not **Approved Groups**.
5. Checker reviews the same reference and independently approves, returns or rejects using the available actions.
6. Maker corrects a returned request and resubmits.
7. Confirm approved sanctioned count for the intended date before allocating seats.

Example: sanctioned IT E1+E2 = 2 means two seats shared across the approved combinations, not two seats at each grade. HR may use permitted combinations, but an E0 entrant cannot be promoted directly to E2 without an approved exact path.

**Vacant seat** = an existing available post. **Unallocated capacity** = approved strength not yet allocated to a created seat. Do not create duplicate seats to record an in-situ grade change on an existing occupied seat.

## 7. Post creation and identity change

### 7.1 Before submitting

Have the approved group or explicit unmapped reason, department/designation/grade, effective date, sanction/order reference and required parent-post references ready.

Create/confirm higher reporting posts before dependent posts. For initial Head of Organisation setup, use an existing top post where available. The inspected new-post form requires Operational Reporting even though the backend has a special first-HoO bootstrap rule. If no top post exists and that form blocks creation, report the setup issue to IT; do not create a false parent or cycle.

### 7.2 Maker

1. Open **Post Requests** → **+ New Request**.
2. Select **New Post Creation** or **Identity Change**.
3. For Identity Change, select the existing **Target Post**. Do not create another seat for the same permanent identity.
4. Enter proposed title, department, designation/grade and effective date as required.
5. Choose sanctioned group; if legitimately unmapped, choose the explicit reason and enter justification.
6. Choose **Operational Reporting Post**. Choose Administrative Reporting/Accepting Authority where applicable.
7. Verify reference numbers and evidence; select **Submit Request**.
8. Save the request number and hand it to the checker.

### 7.3 Checker

1. Open **Approvals** and locate the request.
2. Review proposed identity, group/capacity, effective date and hierarchy.
3. Inspect **Hierarchy Health** and request impact preview where available.
4. Decide using the available approval/rejection controls and record remarks.
5. Confirm the result in **Post Register**, **Audit Trail** and relevant history.

### Hierarchy rules to remember

- Operational reporting is required for normal posts; Head of Organisation is the terminus.
- Head of Organisation must have no further reporting/reviewing/accepting parent links.
- The same higher post can appear in multiple reporting categories where permitted.
- Multiple lower posts can report to one higher post.
- Self-reference and cycles are invalid. The current post cannot be its own parent.
- Select the post; displayed employee details identify its current holder, not a permanent person-based hierarchy.

## 8. Map legacy posts and configure authority

### 8.1 Legacy reconciliation

Open **Legacy Reconciliation** and identify active unmapped seats. Review original sanction, current identity and intended group. Submit mapping through the governed request/identity-change route offered by the application. Independent approval applies; a dashboard selection is not a direct assignment.

After approval, confirm the seat resolves to the correct group on the effective date and capacity totals agree. Keep an explicit reason for legitimate unmapped records.

### 8.2 Authority Management

1. Personnel maker opens **Authority Management** → **New Request**.
2. Choose type: Head of Organisation, Director, HOD, Regional Manager or DPC Manager.
3. Select the authoritative seat and required department/RO/DPC scope, effective date, source order and HOD precedence where applicable.
4. Submit; a different HR approver reviews and confirms.
5. Use available resolution preview and inspect the incumbent result.

An approved configuration can still be **VACANT** when the seat has no eligible holder. **AMBIGUOUS** is a defect to resolve, not permission to choose someone manually.

Keep authority and hierarchy separate: selecting an Operational Reporting Post does not itself configure a Director/HOD authority type. Conversely, configuring Head of Organisation does not fix every lower post's links.

Resolve configured-vacant/ambiguous authority before relying on leave/attendance routes. An absent HOD configuration may permit the implemented hierarchy fallback in its specific routing flow; a configured vacant/ambiguous HOD fails closed there. Do not generalize this fallback to every sanction rule.

## 9. Establish incumbency and operate movements

**Personnel maker submits; HR checker approves.**

1. Open **Movement Requests** → **New Request**.
2. Choose the correct movement type, employee, source and destination as required. Use the employee's actual source seat.
3. Select the draft's **Submit** action.
4. Enter **Effective Date**, **Order Reference**, **Order Date** and reason; select **Submit for Approval**.
5. Checker selects **Review**, verifies seat availability, employee facts/order and date, then approves or rejects.
6. Where the approved request presents **Activate**, perform that action only at the authorized effective stage.
7. Verify **Posting History/Incumbency History** and **Post Register** together.

Expected result: correct assignment type and dates; source release and target occupancy consistent with the approved movement. Substantive, acting, additional-charge and look-after assignments have different authority/occupancy consequences. Do not treat LOOK_AFTER as an eligible authority holder.

If a future movement is approved, do not infer that joining has happened. A promotion-reserved target is unavailable to another order. Never manually clear its state to force movement.

## 10. Seniority comes before freezing R&P candidates

| Step | Role | Action / confirmation |
|---|---|---|
| 1 | HR_MAKER_PERS | Create/prepare the organisation-wide approved seniority unit and draft entries |
| 2 | HR_MAKER_PERS | Record regular appointment/promotion dates, selection/select-list order and supporting references; resolve ordering diagnostics |
| 3 | HR_ADMIN_PERS | Review and publish provisional snapshot with configured representation period |
| 4 | Employees | Submit own-entry representations within the published window, with evidence |
| 5 | HR_ADMIN_PERS | Examine representations and record reasoned decisions/corrections |
| 6 | HR_ADMIN | Independently approve the final register after unresolved matters are cleared |
| 7 | HR_ADMIN_PERS | Publish the approved final list; do not change approved contents during publication |
| 8 | Case maker | Use the compatible authoritative final-published version for the case cutoff |

Do not rank simply by employee number or DOB. Ad-hoc/officiating service alone gives no regular seniority. Approved batch order/feeder order and expressly prescribed quota rules apply. Exceptional seniority requires competent-authority evidence.

Separate units need an approved rule/order; office/location by itself does not create a new register. Deadline extension requires the configured competent authority and order/reason. A correction after publication follows the controlled successor workflow rather than overwriting published history.

## 11. R&P rules, eligibility and case/panel

### 11.1 Rules and eligibility

The R&P rule is the approved configuration for a promotion path. Configure it before relying on eligibility previews or creating a case. The rule maker is **HR_ADMIN_PERS**, not automatically HR_MAKER_PERS; case preparation is a separate permission.

| R&P Rules function | Authorized actor | Permission |
|---|---|---|
| View approved rule register, requests and path preview | Personnel/HR and authorized AUDITOR/DIRECTOR/CMD | POST_RP_VIEW |
| Submit create/amend/activate/deactivate request; withdraw/resubmit where allowed | HR_ADMIN_PERS | POST_RP_SUBMIT |
| Approve, return or reject submitted request | HR_ADMIN | POST_RP_APPROVE |

#### A. Prepare the inputs before raising a rule request

1. Confirm both sanctioned groups exist with approved scope and allowed grades.
2. Identify the exact **feeder group and feeder scale(s)** and **target group and target scale(s)**.
3. Establish the approved cadre, promotion mode, policy/source reference and business validity dates.
4. Decide whether the rule is organisation-wide or applies to an exact department/RO/DPC tuple. Do not fill these fields merely because an employee happens to work there.
5. Check **R&P Rules → register** for an existing active approved version covering that path/scope/date.

| Input | What to check |
|---|---|
| Rule code/title | Identifies the governed configuration; reuse a rule through amendment rather than accidentally duplicating it |
| Feeder/target groups | Approved correct functional/organisational groups |
| Feeder/target scales | Exact approved entry/advancement path; clubbing alone gives no grade entitlement |
| Department, RO, DPC | Exact scope; blank means organisation-wide, not wildcard fallback |
| Promotion mode | Approved policy for this path, not a selection made for convenience |
| Effective from/to | Governing policy applicability, not merely the date of data entry |
| Source reference/remarks | Traceable R&P rule/order and explanation of proposed change |

#### B. Submit the governed request

Choose the applicable request operation:

- **CREATE_RULE:** introduce a new approved path.
- **AMEND_RULE:** propose a successor effective version of an existing rule; retain predecessor history.
- **ACTIVATE_RULE / DEACTIVATE_RULE:** propose the supported lifecycle change against the existing rule.

The backend supports these request operations. **The inspected R&P Rules page does not contain a confirmed new-rule/amendment entry form.** It currently exposes the register, request decisions and promotion preview. If your deployed build also lacks that form, have the authorized application team identify the supported request-entry interface. Do not use direct SQL or invent a browser workaround. This is a GUI availability qualification, not an instruction to bypass governance.

When a supported entry interface is available, the authorized maker submits the completed proposed fields, retains the request number and hands it to HR_ADMIN. AMEND/ACTIVATE/DEACTIVATE must identify the existing rule.

#### C. Checker decision on the Requests tab

1. HR_ADMIN opens **R&P Rules → Requests** and locates the **SUBMITTED** request.
2. Compare source order, groups/scales, cadre, scope, dates, promotion mode and existing approved versions.
3. Select **Approve**, **Return** or **Reject**.
4. Enter mandatory remarks for Return/Reject; approval remarks may be optional on this screen.
5. Confirm the decision and verify the resulting approved register/version.
6. On a RETURNED request, the maker reads the remarks and uses the supported correction/resubmission route. The page provides **Resubmit**, but no confirmed returned-field editor; do not resubmit unchanged facts when the correction requires editing.
7. Withdrawal is available to an authorized maker for a submitted request where ownership/state allow it.

Self-approval is prohibited under the applicable maker/checker rule. Approved-rule overlap checks use the full scope and effective applicability. Unapproved requests are not themselves effective promotion policies.

#### D. Promotion Preview versus employee Eligibility & Vacancy

On **R&P Rules → Promotion Preview**:

1. Enter Feeder Group ID and Target Group ID using the correct register references.
2. Select Department/RO/DPC only for the rule's exact scope.
3. Run the preview and read coverage, target allowance, capacity and rejection reasons.
4. With no scope supplied, expect only an organisation-wide rule. An unmatched scope must not silently choose another scope's rule.

This screen checks a path. It does not authorize a particular employee or create a promotion. The inspected UI passes group and scope fields but does not expose all backend grade/date parameters. Use **Eligibility & Vacancy** for the employee/business-date checks supported there; do not interpret a group-only preview as proof of an exact employee grade path.

Before moving to Case Management, confirm the employee has the correct substantive feeder incumbency and grade as of the business date, the target scale is permitted, capacity is available under the applicable method, and final-published compatible seniority exists.

#### E. Worked grade examples

| Situation | HR action |
|---|---|
| IT E1+E2 group; E0 feeder employee | Use an explicit E0→E1 approved path. Shared E1/E2 capacity does not permit direct E0→E2 |
| Two occupied E1 seats in a two-seat E1+E2 group | Consider E1→E2 only under an explicit approved in-situ path and its eligibility rules; do not create two extra E2 seats solely for these promotions |
| Same path exists for two different approved scopes | Select the exact applicable scope; do not merge configurations |
| No approved matching rule, wrong feeder scale or cross-cadre | Stop the case/promotion handoff and resolve the policy/configuration issue through governance |
| Proposed policy changes prospectively | Submit amendment with the approved effective date; do not rewrite predecessor history |

R&P is a sequence: **approved rules → dated eligibility/vacancy check → authoritative seniority → frozen case/candidates → recorded selection → approved panel → order approval → authorized execution**. Rule configuration, case approval and movement execution are different functions and different handoffs.

There must be an approved explicit feeder-grade/target-grade rule. Same scale group alone does not authorize in-situ promotion. Cross-cadre movement remains blocked unless an approved future governance workflow enables it.

### 11.2 Case sequence

1. **HR_MAKER_PERS:** open **R&P Case Management**, create case/scope/cutoff and select authoritative seniority reference.
2. Review vacancy facts and resolve blockers before freezing. Frozen facts are evidence, not editable live seat allocation.
3. Freeze the case and enlist candidates through the supported action.
4. **HR_ADMIN_PERS:** record the permitted assessment/proceeding information and moderation reasons. Use configured/implemented scoring requirements; do not invent a new method during entry.
5. Review drift flags and candidate/seat allocation.
6. **HR_ADMIN:** independently approve/lock the panel.
7. Confirm ranks, reserve indicators, validity and audit evidence.

DPC composition and sealed-cover matters remain outside HRMS. Panel approval does not itself change the employee's post.

## 12. Promotion order and execution

| Sequence | Actor | Task |
|---|---|---|
| 1 | HR_MAKER_PERS | Create order from eligible approved panel entry and exact target; submit |
| 2 | HR_ADMIN | Review and approve with independent actor controls |
| 3 | System/authorized workflow | Future-effective target is reserved for its owning order; employee is not moved early |
| 4 | HR_ADMIN_PERS | Execute when due; automatic deferred path applies where enabled |
| 5 | Personnel/auditor | Verify resulting source/target incumbency, reservation outcome, timeline and processing diagnostics |

Maker, approver and executor must satisfy the implemented separation checks. Reserve draw requires an actual reserve entry, a valid permitted trigger, authority reference/evidence and eligible exact target. Do not use it to bypass merit, panel validity or capacity rules.

For failures, read diagnostics and correct the authoritative cause before authorized Retry. Confirm a prior execution did not already succeed. Timeline and idempotency protect replay; repeated clicks are not a troubleshooting method.

`DRIFTED_TARGET` means the selected seat no longer satisfies the frozen/approved target evidence or resolver conditions. Review the exact order/seat/case history. Do not remove validation or choose an unrelated seat to hide the issue.

## 13. Separation and vacancy release

1. **HR_ADMIN_PERS:** open Separation, select employee and authoritative substantive seat.
2. Choose retirement, resignation, termination, death or deputation-out as supported; enter effective date and evidence/order.
3. Submit and hand the reference to **HR_ADMIN**.
4. HR approver reviews independently; perform approval/effective action presented by the workflow.
5. Confirm the incumbent ended on the intended date and the **same existing seat** is vacant.
6. Inspect the separation timeline and posting history; verify planning reflects the outcome.

Do not delete the post or create a replacement post merely because an employee left. Do not run a second generic release for the same completed separation. Payroll settlement, pension/PF settlement and other post-separation finance actions belong to their own workflows.

## 14. Workforce planning, exceptions and dashboards

Open the PIMS summary, then Post Management details using the linked date/scope filters.

| Figure | How HR should interpret it |
|---|---|
| Sanctioned | Approved strength for the stated basis/date |
| Allocated | Created seats mapped to the group |
| Occupied / vacant | Seat position; inspect history for historical interpretation |
| Reserved | Seat held by its owning promotion workflow |
| Unallocated | Capacity available for approved seat planning, not an existing vacancy |
| Projected vacancy | Retirement/approved separation forecast, not an actual released seat |
| Pending workflow | Request/order status, not another physical seat |

Review diagnostics before using totals. Current group filters do not necessarily scope every workflow overlay; source definitions and historical limitations are documented in the technical reference.

Planning exception sequence: authorized Personnel maker enters finding/reference, reason and evidence → submits → different HR checker approves/returns/rejects with remarks → maker edits/resubmits a returned request. Inspect the timeline.

Exception approval records a decision. It does not add sanctioned capacity, release a reservation, create a post or authorize recruitment/promotion by itself.

## 15. End-of-task checks by role

| Actor | Before handing off |
|---|---|
| Employee | Right subject/domain, complete evidence, request reference retained |
| Maker | Right post/group/scope, approved source order, business date, no duplicate pending request |
| Reviewer/approver | Independent actor, evidence checked, unresolved diagnostics handled, decision remarks recorded |
| Executor/publisher | Approval exists, effective date/validity satisfied, action changes only intended domain |
| Auditor | Reference connects request → decision → effective result → history; anomalies recorded for owner |

For every completed post/personnel change, inspect the register and timeline—not only the success notification. For future-dated actions, inspect pending/reserved state instead of expecting immediate occupancy.

## 16. Common problems and correct response

| Symptom | First action | Avoid |
|---|---|---|
| Menu/button absent | Check intended permission, active assignment, scope, request state and whether you are its maker | Assuming HR_ADMIN can perform every maker/recorder action |
| 403/access denied | Confirm your account/permission; ask authorized administrator to review assignment | Sharing another person's login |
| Returned request | Read remarks; maker corrects through edit/resubmit where supported | Creating duplicates without checking old request |
| No configured authority / vacant / ambiguous | Inspect authority configuration and eligible incumbent | Typing a person as an ad-hoc replacement authority |
| Occupied/frozen/abolished/reserved target | Inspect exact seat and owning workflow | Clearing flags or editing database records |
| Missing seniority / unresolved ordering | Finish compatible final publication or correct authoritative evidence | Using a draft register as authoritative |
| Server error / inconsistent history | Record request reference, action, IST time and displayed error; report to IT | Repeated approvals, manual SQL, deleting audit/history |
| Locked verified employee domain | Use the offered governed correction route | Generic editing/unlocking |
| Dashboard unexpected totals | Check date/group, stock versus workflow, forecasts and diagnostics | Treating all cards as disjoint counts of seats |

## 17. Boundaries and follow-up

Recruitment expansion is currently outside the user's HRMS scope. Existing requisition/appointment code may still be visible to authorized users; this manual does not instruct new recruitment rollout.

LTC policy, entitlement and sanction ledger migrations were applied through V171. Their application/leave/bill integration screens must be documented separately when the actual UI flow is available. Reimbursement is owned by the bill section and should be linked by LTC sanction reference, not independently entered as approved payment in PIMS.

Full e-Service Book replication remains future work. Use the current Service Book timeline within its existing capability; do not expect the complete physical-book PDF, LTC reimbursement account or certification features yet.

For technical definitions see [PIMS module reference](PIMS_MODULE_REFERENCE.md), [database dictionary](PIMS_DATABASE_DICTIONARY.md) and [controller access inventory](PIMS_CONTROLLER_ACCESS.md). Those snapshots are dated and must be refreshed after schema/permission changes. This manual does not change application access or operational data.
