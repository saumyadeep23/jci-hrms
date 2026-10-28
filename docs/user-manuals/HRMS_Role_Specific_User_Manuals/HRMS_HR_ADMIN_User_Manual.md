# JCI HRMS | HR_ADMIN

Module-wise User Manual

Version 1.0 | 25 October 2026

## Getting started
Use the HRMS address supplied by your organisation. Sign in with your own account. Complete account activation or password setup when requested. Use Forgot Password if available; contact the account administrator if the account is locked or not linked to your employee record.

On the dashboard, open the Employee Workspace tiles for personal tasks. Many self-service functions appear as dashboard tiles rather than separate sidebar entries. Use the sidebar for administrative workspaces. A visible tab does not by itself authorize a decision: your assignment, office coverage, effective post and the record's current stage are checked when you act.

Before submitting anything, confirm employee code, dates, financial year or period, supporting documents and the selected record. Save the generated reference. Reopen the record after a successful action and confirm its status/history. A saved draft has not entered the approval queue.

Keep passwords private, use your own account for decisions, and sign out when finished. After a session timeout, sign in again and check whether the last action succeeded before repeating it.

## Role and module map
HR_ADMIN is an HR administration/business approval role. It is distinct from HR_ADMIN_PERS, HR_ADMIN_BILL, HR_ADMIN_EST and the corresponding maker roles. An account can hold more than one authorized assignment, but each workflow still checks its permissions, scope and actor separation.

| Module | HR_ADMIN responsibility | Separate handoff |
|---|---|---|
| Accounts and onboarding | Authorized user/employee administration | Employee activates/registers; technical issues to IT |
| Personnel and records | Review supported changes, evidence and service history | Personnel maker/verifier where required |
| Establishment and career | Approve permitted governed requests | Maker, recorder, executor or publisher |
| Attendance and leave | Administer periods/rules; process assigned decisions | Designated sanction authority; Payroll |
| LTC | Sanction routed applications | Scrutiny desk and reimbursement processing |
| Claims and bills | HR verification/receipt and bill preparation where granted | Finance sanction, D(F)/MD for Medical, Disbursement |
| Basic pay, payroll and declarations | Operate only granted preparation/checking functions | Authorized Payroll/Finance roles |
| Reports and audit | Inspect authorized reports and histories | Business owner resolves exceptions |

## User accounts, roles and registration
Open System Administration > User Onboarding and Biometric Registration. This is account administration; use the employee onboarding wizard for creation of the personnel record.

1. Search/select the employee and confirm code, employment status and existing account.
2. Inspect the account state and available onboarding/activation actions. Complete the required fields and issue activation through the offered process.
3. For access changes, open the account's role controls. Select the authorized role and scope, then Add role and confirm the displayed assignment.
4. Check that the final assignment is correct. Revoke obsolete access through the available control when authorized.
5. Use password-reset or Unlock only when your account has the relevant action. Follow the account recovery process without asking the employee to disclose a password.
6. Review biometric/device registration through the authorized workbench and confirm the correct employee/device before deciding.

Office coverage follows the employee's current posting and hierarchy. OFFICE covers the posting office; REGION covers the resolved RO and subordinate offices; HO requires an HO posting; ALL_JCI is organisation-wide. Missing/invalid posting can prevent access. Do not grant ALL_JCI merely to clear a routine access error. MD/D(F) Medical authority also requires the actual effective post-holder configuration.

## Employee onboarding and personnel directory
Open PIMS Workspace > Employee Directory to search by employee code/name and verify the correct employee and office. Use New Onboarding Wizard for a new employee; use Onboarding Drafts to resume existing work.

1. Check for an existing employee/draft to avoid duplicates.
2. Complete the wizard's identity, employment, posting and other required sections using approved appointment and personal documents.
3. Select valid master values; verify dates, category, bank and family/qualification details in the applicable sections.
4. Save the draft and resolve every validation issue before final submission/completion.
5. Reopen the created employee and check code, status and posting. Account activation is a separate task.

For later corrections use the governed change desks. Do not create another employee or new onboarding draft to amend an existing employee's service facts.

## Personnel change requests and migrated-data verification
Open the corresponding Personal Particulars, Bank Account, Qualification, or Family & Nominee change-request desk. Review the proposed/current values, effective date, evidence and any verification flags before using the permitted decision. Record clear remarks. Confirm the approved domain/register and, for a bank change, the active payroll account.

For migrated data, open Data Verification and select employee/domain. Use Start take-on where available, reconcile data to source evidence, complete required checks and the verification declaration, then Verify & permanently lock only when the domain is correct. Confirm Verified & locked and the recorded verifier/date. A later correction must use the governed domain process.

Review Data Changes & Discrepancies for employee-raised corrections. Preserve references and evidence. Assign unsupported or locked-data corrections to the responsible Personnel workflow rather than editing another domain to conceal a mismatch.

## e-Personal File and e-Service Book
Open the employee's e-Personal File through an authorized personnel context. Verify document ownership, section, date and content before completing available upload, evidence-linking or verification actions. Use e-Personal File Configuration only when the relevant configuration permission is present. A configuration grant and business verification authority are distinct.

Use HR e-Service Book Workspace to search service books, review legacy digitisation approvals and resolve evidence exceptions. Reconcile service events with approved orders and linked evidence. Use the action returned by that workflow and confirm the final employee timeline. Check current records separately from legacy take-on evidence; an uploaded document does not automatically create an authoritative service event.

## Masters and APAR cycle administration
Open PIMS Masters/Master Data Console for the permitted department, designation, grade/pay-scale and other reference functions. Search existing values, check the authorized order/effective date, make the permitted change and verify its appearance in the intended form. Some location masters and audit screens require technical administration access.

Use APAR Cycles to manage the available cycle setup/actions. Check period and participant assignments before advancing a cycle. Employee self-appraisal, reporting, reviewing and representation decisions remain assigned participant tasks. Use Disciplinary Tracker for authorized disciplinary records and supporting references; restrict handling to the intended employee/case and preserve the record history.

## Sanctioned strength, posts and hierarchy
The approved sanctioned group defines capacity; the Post Register defines individual seats; incumbency identifies the employee occupying a seat. Keep all three consistent for the same business date.

1. Open Sanctioned Strength and review the submitted group/count, permitted designation/scale combinations, scope, effective date and sanction order.
2. Independently decide the request using the available approval/return/rejection actions. Verify the result under approved groups.
3. Open Post Requests / Approvals. Review new-post or identity-change proposals, target seat, group capacity and parent links.
4. Inspect impact/Hierarchy Health where available; check operational reporting, administrative/accepting links and the Head of Organisation terminus.
5. Record the permitted decision and remarks. Verify the Post Register, effective identity and audit history.
6. Review legacy reconciliation and holds through their dedicated workspaces. Resolve the cause before dependent transactions continue.

A vacant seat is an existing available post; unallocated capacity is strength not yet allocated to an individual seat. For identity changes, keep the existing target post. Reject self-links/cycles and fictitious parent posts. Creator/approver separation applies where enforced.

## Authority configuration, movements and joining
Authority Management: review the Personnel maker's requested Head of Organisation, Director, HOD, RM or DPC Manager authority. Check seat, department/office coverage, precedence where relevant, effective date and source order. Independently approve when valid, then inspect resolution and current incumbent. VACANT or AMBIGUOUS authority must be resolved before relying on downstream routing.

Movement Requests: review employee, actual source and destination seat, movement type, dates and approved order. Decide through the available controls. Where Activate, release or joining is a separate action, hand off to the authorized executor and confirm completion. Check both Incumbency/Posting History and the Post Register; approval alone may not make the new posting effective.

Approved hierarchy links and configured authority types serve different purposes. A changed reporting post does not itself assign Director/HOD authority. Effective incumbency, not a typed employee title, determines the resolved holder.

## Roster, R&P rules, seniority and promotions
Roster Mapping / Roster Register / Establishment Summary: review the correct cadre, office, business date and mapping. Reconcile sanctioned, occupied, vacant, reserved and unallocated values; investigate holds before using a vacancy for selection.

R&P Rules: review an exact feeder-to-target path, scope and effective dates against the approved rule before approving a submitted rule request. Eligibility is an assessment against rules, service facts and vacancy conditions; it is not promotion sanction.

Seniority: the Personnel team prepares/publishes the relevant draft/provisional version and processes representations through the permitted stages. As final approver, inspect the ordering basis, representation decisions and final version before approval. Verify final publication where publication is separate. Use authorised seniority versions for dependent cases.

R&P Case Management: review frozen eligibility, vacancy/seniority evidence, proceedings, assessments and panel. Decide only at the authorized case stage. Panel approval does not change incumbency.

Promotion Orders: review the selected employee, panel/rule basis, destination seat, effective date and order reference. Approve independently, then hand off for execution. Distinct maker, approver and executor controls may apply. Confirm execution, reservation usage, movement and timeline results; inspect a failed execution before retrying.

## Recruitment, separation and workforce planning
Recruitment: inspect authorized requisitions against available strength/vacancy and supporting approvals. Appointment preparation and joining are separate stages; confirm actual joining and resulting incumbency before treating a post as occupied.

Separation: review the submitted employee, separation type/date, current seat and authority/evidence. Approve through the separation workflow, then verify the effective action when due. Confirm the old incumbency ends and the existing post's vacancy state updates. Terminal dues, no-dues and beneficiary payment require their own settlement/Finance steps.

Workforce Planning and establishment analytics: set the business date/scope, review stock and workflow indicators, and investigate diagnostics. Route planning exceptions through submission/independent approval where provided. A forecast or dashboard count does not authorize a post, appointment or payment.

## Attendance administration and monthly finalisation
Open Attendance & Shifts. For Duty Rosters & Shifts, review employee/office, dates and shift assignments before saving authorized changes. Device Management & Approvals requires its own permissions.

Regularization Approvals: review only assigned requests, compare dates and evidence to actual attendance, and record the supported decision. The designated authority can be an employee with only baseline USER access; HR_ADMIN does not automatically replace that route.

BAS Log Import: select the source/period, prepare the batch, inspect parsed rows and reconciliation errors, then use the authorized approval/posting action. Check processing results before importing again. Some preparation permissions belong to Personnel/Establishment roles; final approval is separately controlled.

Payroll Period Finalisation: choose the intended period/coverage, review unresolved attendance/leave/regularization and payroll-impact exceptions, run available checks and finalize only when ready. Confirm the final state and record the reference. Later corrections must use the supported adjustment/reopen route, where authorized.

### Office Attendance Concessions
Requires HR_ADMIN with the specific concession permission at ALL_JCI scope. Use it only against an authorized office attendance relaxation.

1. Select Attendance date and the approved full-day relaxation or revised start/end/grace settings.
2. Add the required coverage: Individual office, Region, DPC or All offices. Verify every target.
3. Enter supporting reference/reason as required and select Create immutable draft.
4. Recheck the saved draft, then Approve draft when authorized.
5. Confirm Concession history for that date. Use the supported revocation control with a reason for a withdrawal.

Raw punches remain unchanged. The application recalculates derived attendance and raises payroll corrections for finalised periods; inspect those outcomes rather than altering punches.

## Leave administration, routing and late condonation
Sanction / Forwarding Workbench: review applicant, dates, type, route/history and Link Officer state. Forward sends to the next frozen route authority; do not select an arbitrary substitute. Sanction is available only at the permitted final stage. Review missing/revalidation flags before forwarding or sanctioning; record clear rejection remarks where needed.

Leave Baseline Take-On: reconcile imported entitlement/ledger to evidence and use the permitted preparation/checking stages. Leave Rules & Configuration, Leave Types & Eligibility and Sanction Authority & Routing each require their own permissions. Review effective dates, scope, conditions and approval history; do not change rules to bypass an individual rejected request.

Leave Administration (Late Attendance / CL Penalties): prepare/review the cycle's cases, evidence and prior history through the permitted maker/checker sequence. Forward/compile the authority batch as allowed. After the designated authority approves condonation, the authorized HR Personnel actor posts the reversal and closes the cycle when complete. Confirm the ledger entry. An authority decision alone does not restore leave balance.

EL Encashment: inspect the employee's balance/pool, eligibility and evidence for the HR stage. Resolve reconciliation exceptions, make the permitted HR decision, and hand cleared applications to Finance. Finance sanction, payroll scheduling/supplementary payment and reversals require their own authority.

## LTC scrutiny and sanction
Open Leave Travel Concession > Scrutiny & Sanction.

1. Open the routed submitted/recommended application and inspect entitlement, block, approved leave, journey, travellers and validation/history.
2. The scrutiny officer uses Take up scrutiny, then Return for correction with a reason or Recommend.
3. The routed sanctioner reviews a RECOMMENDED application, then selects Sanction LTC or Reject, recording required remarks.
4. Verify sanction reference, entitlement consumption and history; follow reimbursement handoff separately.

Normal routing is HR_ADMIN_PERS scrutiny followed by HR_ADMIN sanction. An HR_ADMIN_PERS applicant routes through HR_MAKER_PERS scrutiny and HR_ADMIN sanction. An HR_ADMIN applicant routes through HR_MAKER_PERS scrutiny and HR_ADMIN_PERS sanction. No applicant processes their own application.

## Medical, CEA and TA/DA processing
Medical Reimbursement Claims > Bill Section: open an in-scope assigned claim, confirm claimant/patient, submitted version, treatment evidence and itemized expenses. Record admissibility/allowed amounts and the supported HR decision under the appropriate permissions. Check line-to-document links and record reasons for reductions or adverse decisions. Finance creates the sanction; D(F) concurrence and MD approval are subsequent version-specific gates.

CEA workspace > HR Verification: inspect the eligible dependent, period, declarations and educational/hostel evidence. Use the permitted verification/return/rejection action and verify Claim Log & Trail. Finance Sanction is separately permission-controlled. Do not act on your own claim.

TA/DA Workspace > Receipt & Verification: select the correct submitted claim/version, record physical-bill receipt and verification evidence, and complete the permitted checking stage. Use Examination & Sanction only with the Finance permission; the HR receipt stage does not grant sanction authority.

Policy & Rate Masters and TA/DA Policy & Entitlement are separate configuration functions. Use approved rates/effective dates and the governed change controls. Do not change master rates to make one claim pass.

## Employee Claims & Bill Workspace and basic pay
Use Employee Claims & Bill Workspace for the available claims, payment-ready items, arrear ledger, Payroll Workspace and bill/payroll-batch functions. Confirm source reference, sanctioned version, amount and any unpaid/duplicate flags before preparing a bill/batch. The Payment Ready Inbox is a processing queue; it is not proof of bank payment.

Basic Pay Register: select employee and as-on date, inspect current/history values and effective orders. Annual Increment Batch Run: select the applicable run period/date, inspect attendance/eligibility and held cases, perform the permitted run and review employee results. Batch Run History provides drill-down for confirmation. Follow the supported post-batch action for held/exception cases and avoid duplicate runs.

Payroll Masters, DA Rate Manager, payroll preparation/finalisation/reversal and NPS compliance require their own granted roles/permissions. Inspect attendance readiness, employee/bank facts, claims and deductions before a permitted payroll action. Preserve maker/checker handoffs. A global Payroll Readiness assessment requires ALL_JCI claims-workspace access and may be denied to narrower scopes.

## NPS, TDS, payments and specialist boundaries
NPS Declaration Desk / Compliance Dashboard: select period, inspect employee declarations and exceptions, process only permitted review/compliance actions and hand resolved data to Payroll.

TDS Workspace: administrative Salary TDS Review / Employee Declarations tabs depend on their permissions. Review the correct year, source values and declaration status, record a permitted decision and verify its result. My Declaration and My Statement are personal functions.

Payments & Remittance: HR_ADMIN alone has no default remittance grant. Authorized FIN_MAKER_DISB users prepare; FIN_ADMIN_DISB/FIN_ADMIN users check and manage applicable payment stages. Hand off source-ready liabilities with their references. Payment authorization, bank submission and reconciliation are separate; only a confirmed payment/reconciliation outcome establishes settlement. Bank-file export has an additional restricted permission.

CPF trust administration and JCIECCS administration require specialist roles. Do not treat the HR_ADMIN title as permission to sanction CPF/co-operative loans, run interest or reverse financial transactions. Use the employee self-service facilities for your own requests and refer operational work to the assigned specialists.

## Reports, evidence and daily handover
Use PIMS Reports, ALMS Reports and the available module registers with the intended office, period and business-date filters. Check report basis before exporting; share only with authorized recipients. System Audit Logs may require technical administration access; module histories are available through their own grants.

At day end, check returned/pending requests, authority failures, unexecuted approvals, attendance/payroll exceptions and unhanded bills. For each unresolved item record reference, current stage, responsible desk, reason and required next action. Verify completed work against the final register, timeline, ledger or payment result.

## Troubleshooting and support
| Symptom | What to do |
|---|---|
| Missing tile/tab or access denied | Check employee link, assignment, scope, posting and employment eligibility with the administrator. A visible tab does not establish authority. |
| No items in queue | Confirm the queue loaded successfully; check filters and whether the item is actually assigned to you. An error is not an empty queue. |
| Submit/decision unavailable | Review required fields, evidence, eligibility, stage and blocking messages. Save work and resolve the stated cause. |
| Record locked or changed by another officer | Reload and inspect current history/state before taking another action. Use the governed correction process. |
| Upload rejected | Use the type/size allowed by that screen, a readable file and the correct document category; check the upload result. |
| Approved but result/payment missing | Check execution, publication, reversal posting or payment/reconciliation stage as relevant; contact the responsible desk. |
| Session expired / uncertain result | Sign in again and check status/history before repeating the action. |

For support, provide employee code, module, reference number, period, time, exact displayed error and the intended action. Include a redacted screenshot only if needed; never send passwords or unnecessary bank/medical documents. Use your organisation's designated HR, Payroll/Finance or IT support channel.
