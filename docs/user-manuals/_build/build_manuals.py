from pathlib import Path
from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
import re, json, zipfile

ROOT = Path(__file__).resolve().parents[1]
DATE = '25 October 2026'

COMMON = '''## Getting started
Use the HRMS address supplied by your organisation. Sign in with your own account. Complete account activation or password setup when requested. Use Forgot Password if available; contact the account administrator if the account is locked or not linked to your employee record.

On the dashboard, open the Employee Workspace tiles for personal tasks. Many self-service functions appear as dashboard tiles rather than separate sidebar entries. Use the sidebar for administrative workspaces. A visible tab does not by itself authorize a decision: your assignment, office coverage, effective post and the record's current stage are checked when you act.

Before submitting anything, confirm employee code, dates, financial year or period, supporting documents and the selected record. Save the generated reference. Reopen the record after a successful action and confirm its status/history. A saved draft has not entered the approval queue.

Keep passwords private, use your own account for decisions, and sign out when finished. After a session timeout, sign in again and check whether the last action succeeded before repeating it.
'''

USER = '''## Role and module map
USER is the baseline employee role. Work is limited to your own records unless you are separately assigned a routed officer task. Eligibility, employment category and configured permissions determine which tiles are available.

| Module | Main task | Completion evidence |
|---|---|---|
| Profile and personnel changes | Review and request correction | Approved current values and request history |
| e-Personal File and e-Service Book | Inspect own documents and career history | Correct document/version or timeline entry |
| Attendance | Register device/biometrics; review attendance | Approved registration and recorded attendance |
| Leave and station leave | Apply, track and withdraw where allowed | Application reference and sanctioned status |
| EL encashment | Apply for eligible earned-leave payout | HR/Finance progress and payment status |
| Salary, CPF and Form-16 | View own financial records | Correct period statement/download |
| LTC | Apply against recorded entitlement | Sanction reference and history |
| TA/DA, Medical and CEA | Submit supported reimbursement claims | Submitted version, decision and payment progress |
| APAR | Complete self-appraisal | Submitted appraisal/representation |
| NPS and TDS | File own declarations | Saved/submitted declaration and statement |
| Loans and advances | Review and apply where eligible | Application reference and processing status |

## Profile, bank details and personal changes
Open My Profile and check employee code, name, posting, contact information and the active bank details displayed. Use the available bank-change action for a payroll-account correction. Enter the correct account/IFSC and the evidence requested. A pending bank request does not replace the active payroll account.

1. Open the relevant Employee Workspace tile: Personal Particulars, Qualifications, Family & Nominees, or Data Changes & Discrepancies.
2. Review the existing values and any pending request. Select the change supported by that screen.
3. Enter proposed values and effective date where requested. Upload the required evidence, checking that it belongs to the employee/dependent concerned.
4. Save and submit using the available controls. Record the request reference.
5. Track the request and read reviewer remarks. Correct a returned request through its available action; follow the recorded reason if rejected.
6. After approval, reopen the profile or relevant register and verify the final values.

For family and nominations, verify relationships, dependent particulars and nomination details together. Use a discrepancy request for a locked or unsupported field. Do not submit several requests for the same correction.

## e-Personal File and e-Service Book
Open My e-Personal File to view your authorized personnel documents. Choose the correct section/document, check its date and version, then use the available preview/download. Raise missing or incorrect records with Personnel, quoting the document and employee references.

Open e-Service Book & Career Timeline to review appointments, service changes and career events. The self-service tile is restricted by employment category; it is normally shown for regular employees. Check effective dates and order references. Use an available discrepancy workflow or contact Personnel for corrections. Viewing a record does not certify or change it.

## Attendance, device registration and regularization
Facial attendance is marked only through the secure HRMS mobile app. The browser's Biometric Attendance page displays records and penalties; it does not capture a facial punch.

1. Complete biometric registration and device approval using the available registration/device pages and the instructions from HR.
2. On the approved mobile device, permit the required camera/location access and complete the app's live presence and face verification.
3. Mark attendance through the mobile app and check the result. If verification fails, follow the displayed reason instead of repeatedly registering another device.
4. In the browser, open Biometric Attendance and inspect attendance details for the intended date/period.
5. For a missing or incorrect record, use the available regularization action, enter the actual circumstances and evidence, then submit.
6. Track the decision. Escalate an unresolved item before attendance/payroll finalisation.

Review My Late Penalties where shown. An authority's condonation approval is followed by HR posting the reversal; check the resulting leave entry rather than assuming the balance changed immediately.

## Leave, restricted holidays and station leave
Open Leave Management > Apply & My Leaves from the dashboard or menu.

1. Select Standard Leave, Restricted Holiday, Combined CL + RH, or Station Leave as appropriate.
2. Review entitlement/balance and any overlapping applications. Enter dates, leave type, reason and the fields required by the selected form.
3. Attach evidence where requested. For station leave, provide destination/address and contact details and link the leave application where appropriate.
4. Save a draft if further work is needed. Submit the completed application and retain its number.
5. Track status and history. Where a lookup by application ID is offered, load your own application; an editable draft can be saved and submitted from there.
6. Use Withdraw leave only when the control is available. Confirm the final status and balance after processing.

The sanction route is resolved by the application. For leave longer than three days the workbench may require an active Link Officer; the processing officer must resolve missing/revalidation warnings. Submission alone does not authorize absence. Station leave is a separate permission workflow and has no Link Officer requirement in that workbench.

## Earned leave encashment
Open EL Encashment. Review the displayed EL pool/balance and application conditions. Enter the requested days and supporting particulars, then submit the request when eligible. Record the reference and follow HR clearance, Finance sanction and the selected payment route.

If the EL pool is flagged for reconciliation, contact Personnel for balance reconciliation before resubmitting. The sanctioned amount, deductions and net payment are determined in processing. Do not create a second application merely because an approved item has not yet been paid.

## Salary slips, CPF passbook and Form-16
Open Salary Slips, select the available year/month and inspect or download the issued slip. Check earnings, deductions and net pay. If the period is missing, contact Payroll with the month and employee code; a computed payroll need not yet be an issued salary slip.

Open CPF Passbook for your contribution and balance records. Select the available period, inspect transaction details and use the dispute/correction facility where offered. Quote the transaction/date for a discrepancy. Open Form-16 and choose the available financial year to download the issued certificate. Keep financial documents securely.

## Leave Travel Concession (LTC)
Open My LTC / Apply under Leave Travel Concession or its available dashboard entry.

1. Review recorded entitlement, block/sub-block, validity and carry-forward. Ask HR to provision/correct missing entitlement.
2. Choose entitlement, journey, business date, travel mode/category, approved dependants and the related ALMS leave. Home Town comes from approved personnel data.
3. Select Check travel entitlement and review the response.
4. Save the draft, then Submit to HR. The application validates the application window and reserves entitlement.
5. If RETURNED, select Edit, correct and save, then Resubmit.
6. Follow history and the sanction reference. LTC sanction and reimbursement processing are separate stages.

## TA/DA travel claims
Open My TA/DA Entitlement first and review the configured journey entitlement/rate ceilings. Open TA/DA Travel Claims to prepare the claim.

1. Enter the tour/claim particulars and save the draft.
2. Add the actual journey legs, overnight stays and applicable expense/DA details requested by the form.
3. Add documents and complete the declarations. Review dates, amounts, distances and any entitlement messages.
4. Submit the completed claim and confirm the submission.
5. Download Submitted TA/DA Claim Bill when available. Follow your office's physical-bill handover requirements; the Bill Section records receipt/verification separately.
6. Use View history to follow examination and sanction. Edit or Cancel only in a state that provides that action.

An entitlement lookup is not a sanctioned claim. Finance examination and payment occur after the employee submission and required receipt checks.

## Medical reimbursement claims
Open Medical Reimbursement Claims > My Medical Claims. Use Check My Eligibility before preparing treatment expenses.

1. Select + New Draft Claim and open the generated claim.
2. Complete the Treatment Episode and select Save Treatment Episode. Use the correct patient/dependent and treatment particulars.
3. Add Itemized Expenses. Check each item/category, dates and claimed amount.
4. Under Upload and Identify Evidence, upload documents, Identify each document and Save Identification. Link the appropriate evidence to the expense line using Link.
5. Review all lines, documents and declarations. Select Submit Claim, then Confirm Submission.
6. Under Submission History and Admissibility, inspect the submitted version and use Print This Version if needed.
7. Track Bill Section, Finance and authority progress. Read remarks before correcting any claim that becomes editable again.

The processing sequence is employee submission, Bill Section review, Finance sanction, D(F) concurrence, MD approval, then payment handling when eligible. Authority decisions apply to a specific sanction version. Do not treat a prior version's approval or an eligibility lookup as payment confirmation.

## CEA / Hostel Subsidy
Open CEA / Hostel Subsidy; in the CEA workspace use Employee Eligibility, Employee Claim Form and Claim Log & Trail as available.

1. Check the eligible dependent and claim period against approved family data.
2. Complete the claim type, education/hostel particulars and the expenses/required declarations displayed.
3. Attach the requested supporting evidence and review the amount/eligibility response.
4. Submit the completed claim and save its reference.
5. Use Claim Log & Trail to follow HR Verification, Finance Sanction and subsequent payment processing. Address a returned/rejected claim according to its recorded reason and available action.

If the dependent is missing or incorrect, complete the family-data correction first. HR verification, Finance sanction and remittance are distinct stages.

## APAR, loans, NPS and TDS
APAR: open APAR Self-Appraisal, load the applicable appraisal/cycle, enter the required self-appraisal and submit when complete. Follow the available disclosure/representation actions and record reasons/evidence within the permitted stage. Reporting/reviewing authority tasks require a separate participant assignment.

Loans & Advances: review the CPF/JCIECCS loans and eligibility presented for your account. Use the supported application route, complete amount/purpose/documents and submit. Track sanction, disbursement and recovery separately. General USER access does not grant a co-operative administrator workbench.

NPS Declaration: choose the current financial year where offered, review the permitted contribution choices, enter the declaration and save/submit. Confirm the recorded declaration. An employee declaration and Payroll acceptance/processing are separate steps.

TDS Workspace: open My Declaration or Tax Regime Declaration to choose the financial year and permitted regime/declaration details. Save/submit and verify the recorded result. Use My Statement for the available TDS statement. Apply the rules and deadlines displayed by Payroll; this manual does not prescribe tax rates.

## Routed officer tasks, if assigned
Your baseline employee account may receive a task because you hold a configured post or are an assigned APAR/attendance participant. Open the relevant workbench and act only on records assigned to you. In Leave Sanction / Forwarding, inspect details/history and the resolved next authority; use Forward, Sanction or Reject only when enabled. In Regularization Approvals, verify the attendance evidence and decide the assigned item. Never approve your own request through another person's account.
'''

HR = '''## Role and module map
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
'''

def authority(role):
    md = role == 'MD'
    name = 'Managing Director (MD)' if md else 'Director (Finance) - D(F)'
    action = 'Managing Director: Approve' if md else 'Director Finance: Concur'
    adverse = 'Managing Director: Non-Approve' if md else 'Director Finance: Non-Concur'
    stage = 'MD approval after D(F) concurrence' if md else 'D(F) concurrence after Finance sanction'
    return f'''## Role and module map
This manual covers {name} as an organisational authority. MD and D(F) are not literal application role codes in the current role catalogue. CMD and DIRECTOR are application roles, but those labels alone do not establish the effective MD/D(F) authority. Medical decisions require the resolved current post holder and the applicable office coverage.

| Module | Your task | Access condition |
|---|---|---|
| Employee self-service | Own leave, attendance, records, claims and declarations | Baseline USER and own-record eligibility |
| Medical reimbursement | {stage} | Effective authority post, scope and valid sanction stage |
| Leave / station leave | Forward or sanction routed cases | You are the current assigned authority |
| Late-attendance condonation | Decide batches assigned to you | Batch is assigned/frozen to your employee identity |
| Attendance regularization / APAR | Decide assigned participant tasks | Workflow participant/authority assignment |
| PIMS / establishment / reports | Inspect permitted registers and analytics | Separate view/report grants and scope |
| Payroll / CEA / TA/DA / CPF / payments | Act only if separately assigned | Workflow-specific Finance/HR permissions |

## Start-of-day review and authority prerequisites
Sign in with your own employee-linked account. Review the Medical authority queue and the leave/other routed workbenches that apply to your account. Check pending references, dates and any configuration errors before taking decisions.

For Medical, HR must have approved the relevant authority post configuration and the effective incumbency identifying you as the current holder. Claim access also requires assigned office coverage. Organisation-wide authority dashboards require explicit ALL_JCI coverage. A missing or incorrect posting, vacant/ambiguous post, expired assignment or missing scope must be resolved by the responsible administrator.

The combined Director Finance / Managing Director tab shows both authority panels. A refusal from the other authority's panel can be expected when you hold only your own post. If your own queue fails, distinguish the error from a successful empty queue. If you can see the queue but cannot open claim details, ask the administrator to check the applicable scoped claim-detail access as well as incumbency. Do not decide from a count alone.

## Medical reimbursement - review the claim
Open Medical Reimbursement Claims > Director Finance / Managing Director.

1. Inspect the {'Managing Director awaiting approval' if md else 'Director Finance awaiting concurrence'} panel and select a Claim # from the available queue.
2. Verify claim number, employee code/name, bill status and the latest Sanction Version.
3. Review Gross Sanctioned, TDS and Net Payable. Check that net reconciles to gross less recorded deductions.
4. Review Admissibility & Evidence, comparing claimed amounts and HR-allowed amounts. Inspect the authorized supporting material available through the claim context; seek clarification if required evidence cannot be inspected.
5. Read Authority Decision History, including previous remarks and {'D(F) concurrence for the same current sanction version' if md else 'any earlier concurrence/non-concurrence and version changes'}.
6. Confirm the claim is at your decision stage, within your authority and supported by the required preceding decisions. If a sanction is missing, there is nothing to concur or approve.

{'The MD panel also shows the current cutoff cycle month/year and the number approved in that cycle. Review the displayed cycle before deciding; do not assume a calendar or payroll cycle from the submission date.' if md else 'Concurrence is the Finance Director authority stage following Finance examination/sanction. It precedes MD approval and does not itself release a payment.'}

## Medical reimbursement - record the decision
1. Select {action} for a supported positive decision, or {adverse} for an adverse decision.
2. Enter Remarks. Remarks are mandatory for {'Non-Approve' if md else 'Non-Concur'}; state the specific deficiency and reference clearly. Positive-decision remarks are optional in this screen.
3. Review the selected action and current claim/version, then select Confirm. Use Cancel to leave the decision dialog without submitting.
4. Wait for Decision recorded. Reopen or refresh the claim and verify the new entry in Authority Decision History with your identity and time.
5. Confirm the queue/status has updated. If the request fails or the session expires, check history before trying again.

Only use your own authority controls even though the combined page displays controls for both posts. The application validates the actual authority holder and stage when the decision is submitted.

Your decision covers only the current sanction version. If Finance re-sanctions the claim, review the new version and record a fresh decision when routed. An earlier decision does not authorize the revised amount.

## Medical handoff and exceptions
{'After approval, the claim can proceed to the configured payment-handling stage when all readiness conditions are met. Disbursement staff prepare/authorize/reconcile payment under their own permissions. MD approval is not confirmation that the bank has paid the employee.' if md else 'After concurrence, the claim proceeds to the MD stage under the workflow. Finance/Disbursement handles eligible payment only after required final approval and readiness checks. Concurrence is not payment authorization or bank settlement.'}

For an adverse decision, verify the recorded reason and resulting status. Follow the actual correction/reprocessing route offered by the application; do not assume an automatic return, rejection or resubmission state. Contact the responsible Bill Section/Finance desk using the claim reference where clarification is needed.

For a superseded-version error, reload the claim and inspect the latest sanction before acting again. For a missing authority/configuration error, refer it to HR's Authority Management owner. For scope/access denial, have the administrator verify the approved assignment and posting. Never request another person's login.

## Leave and station-leave decisions
Open Leave Management > Sanction / Forwarding Workbench. Only applications assigned to your current place in their resolved route are actionable.

1. Review Awaiting me, Link Officer needed and Revalidation needed indicators.
2. Search the applicant by name/code or filter by leave type. Select View details and inspect dates, days, reason, supporting particulars and history.
3. Review the current/next authority and the displayed route sequence. Station-leave details include destination, contact, purpose and any linked leave application.
4. Resolve a missing or revalidation-required Link Officer through the offered controls when applicable. The workbench treats leave of three days or less as not requiring a Link Officer; station leave does not use this requirement.
5. Use Forward if the application must continue to its next authority. The system chooses the next step of the frozen route.
6. Use Sanction only when enabled for your stage; use Reject when warranted and record the required reason in the decision dialog.
7. Verify the resulting history/status and next desk. A forward recommendation is not final sanction.

Your designation does not create a universal leave-approval queue. Refer an expected but missing item to Personnel with the application reference so the actual route can be checked.

## Late-attendance condonation
Open the assigned Late Attendance Condonation authority inbox where available (browser path /leave/late-condonation). The inbox lists batches assigned to your employee identity; a general role does not widen it.

1. Select the batch and confirm period, authority type, scope and routing rule.
2. Review employee groups, selected records, case evidence and recent late-attendance history.
3. Select only the records covered by your intended decision.
4. Choose Approve for condonation, Retain penalty, or Return for clarification.
5. Enter the required reason for Retain penalty or Return for clarification; an approval remark is optional. Confirm the decision.
6. Verify the case/history result and hand off any clarification to HR Personnel.

Approve for condonation records your decision only. HR Personnel Admin must post the reversal afterward; no leave-balance change occurs at this authority step. Retain penalty keeps the deduction in force. Returned cases come back after clarification through the supported workflow.

## Attendance regularization and APAR
If assigned regularization cases, open Regularization Approvals, inspect the employee/date, attendance discrepancy and evidence, and make the permitted decision. Verify the resulting state. If you are not the designated authority, refer the case to its routed officer.

For APAR, act only when you are an assigned reporting/reviewing participant and the relevant stage is open. Review the applicable appraisal, period and submitted material, complete the available assessment/decision fields, submit and verify the history. Your own self-appraisal remains an employee task; your designation alone does not authorize reviewing every appraisal.

## PIMS, establishment and management reports
Open PIMS Workspace, Post Management, PIMS Reports or ALMS Reports only where granted. Set business date, office coverage and report period before interpreting figures. Inspect sanctioned, allocated, occupied, vacant, reserved and unallocated counts separately. Review diagnostic exceptions and drill-down/history before requesting corrective action.

An analytics figure is not an establishment approval. Post creation, sanctioned strength, hierarchy/authority changes, R&P panels, promotion orders, recruitment and separation follow their own governed workflows. HR_ADMIN or another assigned actor performs those approvals/executions under the applicable permissions. CMD/DIRECTOR access is not a substitute for those grants.

When downloading an available report, record its date/filter basis and distribute only to the authorized audience. Use module audit/history for the transaction trail. System audit-log access may require a separate technical role.

## Finance and payment boundaries
CEA and TA/DA claims have their own HR/Finance verification and sanction stages. Do not apply the Medical D(F)/MD sequence to these modules by analogy. Use only a separately granted task/tab if your account has one.

Payroll finalisation, TDS review, CPF trust/loan sanction, co-operative operations and supplementary disbursement require their specific grants and actor separation. Payments & Remittance has no automatic CMD/DIRECTOR/MD/D(F) grant. FIN_MAKER_DISB prepares payment batches; FIN_ADMIN_DISB/FIN_ADMIN performs permitted checking/payment stages. Actionable bank-file export needs an additional restricted permission.

For oversight, obtain the authorized report and inspect source reference, sanctioned version, gross/deductions/net, payment state and reconciliation result. Do not treat Ready for Payment, an approval or a bank-submission reference as final settled payment.

## Your own employee services
Your employee-linked account retains personal services under baseline USER, subject to eligibility. Use the User manual in this pack for full procedures.

| Personal task | Where to go | What to verify |
|---|---|---|
| Profile or bank correction | My Profile / My Change Requests | Approved current values; active payroll account |
| Personnel documents/history | My e-Personal File / e-Service Book | Correct employee, document version and effective date |
| Attendance | Secure mobile app; browser attendance history | Approved device/biometrics and recorded result |
| Leave, station leave, encashment | Apply & My Leaves / EL Encashment | Submission reference, decision and balance/payment stage |
| Salary, CPF, annual certificate | Salary Slips / CPF Passbook / Form-16 | Correct month/year and issued document |
| LTC and expense claims | My LTC / TA/DA / Medical / CEA | Own eligibility, evidence, submitted version and trail |
| APAR and declarations | APAR / NPS Declaration / TDS Workspace | Correct cycle/year and submitted state |
| Loans | Loans & Advances | Eligibility, sanction, disbursement and recoveries |

For your own claim/request, use the employee route and the independent reviewing authority required by the workflow. Do not process it by switching to an authority tab or another account.

## End-of-day decision checklist
Check pending cases and adverse/returned decisions. Confirm that each completed action appears in history against the intended reference and sanction version. Identify items blocked by missing evidence, authority configuration, scope or downstream processing. Hand off reference, current stage, reason and required action to the responsible desk through your organisation's normal channel.
'''

TROUBLE = '''## Troubleshooting and support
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
'''

SOURCES = {
 'all': ['frontend/src/App.tsx', 'frontend/src/components/layout/nav-config.ts', 'backend/src/main/java/in/gov/jci/hrms/security/ApplicationRole.java'],
 'USER': ['frontend/src/pages/attendance/AttendancePunchPage.tsx','frontend/src/pages/ess/LeavePage.tsx','frontend/src/pages/ess/TravelClaimPortalPage.tsx','frontend/src/pages/medical/MyMedicalClaimsPage.tsx','docs/pims/LTC_PORTAL_AND_WORKBENCH.md'],
 'HR_ADMIN': ['docs/pims/PIMS_USER_MANUAL.md','docs/pims/PIMS_ROLE_BASED_USER_MANUAL.md','frontend/src/components/pims/pims-navigation.ts','frontend/src/pages/hr/OfficeAttendanceConcessionPage.tsx','docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md','backend/src/main/resources/db/migration/V272__remittance_rbac_permissions.sql'],
 'MD': ['frontend/src/pages/medical/MedicalAuthorityWorkspacePage.tsx','frontend/src/pages/hr/LeaveSanctionQueuePage.tsx','frontend/src/pages/hr/LateCondonationAuthorityPage.tsx','docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md'],
 'DF': ['frontend/src/pages/medical/MedicalAuthorityWorkspacePage.tsx','frontend/src/pages/hr/LeaveSanctionQueuePage.tsx','frontend/src/pages/hr/LateCondonationAuthorityPage.tsx','docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md'],
}

def inline(p, text):
    # Native Word text: keep manual readable without Markdown symbols.
    p.add_run(text.replace('**','').replace('`',''))

def render(role, content):
    title = {'USER':'User', 'HR_ADMIN':'HR_ADMIN', 'MD':'Managing Director (MD)', 'DF':'Director (Finance) - D(F)'}[role]
    stem = f'HRMS_{role}_User_Manual'
    body = COMMON + '\n' + content + '\n' + TROUBLE
    heads = re.findall(r'^## (.+)$', body, re.M)
    md = f'# JCI HRMS | {title}\n\nModule-wise User Manual\n\nVersion 1.0 | {DATE}\n\n' + body
    (ROOT / (stem+'.md')).write_text(md, encoding='utf-8')
    d = Document()
    sec = d.sections[0]
    sec.page_width, sec.page_height = Inches(8.27), Inches(11.69)
    sec.top_margin, sec.bottom_margin = Inches(.72), Inches(.65)
    sec.left_margin = sec.right_margin = Inches(.78)
    for s in ['Normal','Title','Subtitle','Heading 1','Heading 2','Heading 3']:
        st=d.styles[s]; st.font.name='Calibri'; st.font.color.rgb=RGBColor(0,0,0)
    norm=d.styles['Normal']; norm.font.size=Pt(11)
    norm.paragraph_format.space_after=Pt(5.5 if role=='HR_ADMIN' else 7)
    norm.paragraph_format.line_spacing=1.08
    for name,size in [('Heading 1',17),('Heading 2',13),('Heading 3',11)]:
        st=d.styles[name]; st.font.size=Pt(size); st.font.bold=True
        st.paragraph_format.space_before=Pt(15); st.paragraph_format.space_after=Pt(7)
        st.paragraph_format.keep_with_next=True
    d.add_paragraph('JCI HRMS',style='Subtitle')
    d.add_heading(title,0)
    d.add_paragraph('Module-wise User Manual',style='Subtitle')
    d.add_paragraph(f'Version 1.0  |  {DATE}')
    d.add_paragraph({'USER':'Employee self-service and assigned officer tasks.','HR_ADMIN':'HR administration, operational review and governed approval handoffs.','MD':'Authority decisions, routed work and management oversight.','DF':'Finance concurrence, routed work and financial oversight.'}[role])
    d.add_heading('Contents',1)
    for n,h in enumerate(heads,1):
        p=d.add_paragraph(f'{n:02d}  {h}'); p.paragraph_format.space_after=Pt(3)
        p.paragraph_format.line_spacing=1
        p.runs[0].font.size=Pt(10)
    d.add_page_break()
    lines=body.splitlines(); i=0; count=0
    while i<len(lines):
        line=lines[i].strip()
        if not line: i+=1; continue
        if line.startswith('## '):
            count+=1; hp=d.add_heading(f'{count:02d}  {line[3:]}',1)
            if line[3:]=='Troubleshooting and support' and role!='HR_ADMIN':
                hp.paragraph_format.page_break_before=True
        elif line.startswith('### '): d.add_heading(line[4:],2)
        elif line.startswith('|'):
            rows=[]
            while i<len(lines) and lines[i].strip().startswith('|'):
                cells=[c.strip() for c in lines[i].strip().strip('|').split('|')]
                if not all(re.fullmatch(r'[-: ]+',c) for c in cells): rows.append(cells)
                i+=1
            t=d.add_table(rows=0, cols=len(rows[0])); t.style='Table Grid'; t.autofit=False
            widths=[1.52,2.52,2.67] if len(rows[0])==3 else [2,4.71]
            for ri,row in enumerate(rows):
                cells=t.add_row().cells
                for j,value in enumerate(row):
                    cells[j].width=Inches(widths[j]); p=cells[j].paragraphs[0]; inline(p,value)
                    pad=2 if role=='HR_ADMIN' else 5
                    p.paragraph_format.space_after=Pt(pad); p.paragraph_format.space_before=Pt(pad)
                    p.paragraph_format.line_spacing=1.02
                    for r in p.runs: r.font.size=Pt(10)
                    if ri==0:
                        p.runs[0].bold=True
                        shade=OxmlElement('w:shd'); shade.set(qn('w:fill'),'E7E6E6'); cells[j]._tc.get_or_add_tcPr().append(shade)
                trpr=t.rows[-1]._tr.get_or_add_trPr(); trpr.append(OxmlElement('w:cantSplit'))
                if ri==0: trpr.append(OxmlElement('w:tblHeader'))
            d.add_paragraph().paragraph_format.space_after=Pt(0)
            continue
        elif re.match(r'^\d+\. ',line):
            p=d.add_paragraph(); inline(p,line)
            p.paragraph_format.left_indent=Inches(.16)
            p.paragraph_format.first_line_indent=Inches(-.16)
        else: inline(d.add_paragraph(),line)
        i+=1
    foot=sec.footer.paragraphs[0]; foot.alignment=2
    r=foot.add_run(f'JCI HRMS | {title} | '); r.font.size=Pt(9)
    fld=OxmlElement('w:fldSimple'); fld.set(qn('w:instr'),'PAGE'); foot._p.append(fld)
    d.core_properties.title=f'JCI HRMS - {title} Module-wise User Manual'
    d.core_properties.subject='Role-specific operating procedures'
    d.core_properties.author='JCI HRMS'
    # The runtime's starter template may contain decorative paragraph borders.
    for el in list(d._element.iter(qn('w:pBdr'))) + list(d.styles.element.iter(qn('w:pBdr'))):
        el.getparent().remove(el)
    d.save(ROOT/(stem+'.docx'))
    return {'role':role,'file':stem,'sections':len(heads),'words':len(body.split())}

manifest=[render('USER',USER),render('HR_ADMIN',HR),render('MD',authority('MD')),render('DF',authority('DF'))]
(ROOT/'_build'/'manifest.json').write_text(json.dumps(manifest,indent=2),encoding='utf-8')
(ROOT/'SOURCE_REGISTER.md').write_text('# HRMS manual source register\n\nPrepared 25 October 2026 from the current workspace source. Runtime/deployed configuration and individual assignments were not exercised. No live employee data or screenshots are included.\n\nMD means Managing Director; D(F) means Director (Finance). These are authority designations, not new role codes.\n\n'+ '\n'.join('## '+role+'\n'+'\n'.join('- '+p for p in files)+'\n' for role,files in SOURCES.items()),encoding='utf-8')
print(json.dumps(manifest,indent=2))
