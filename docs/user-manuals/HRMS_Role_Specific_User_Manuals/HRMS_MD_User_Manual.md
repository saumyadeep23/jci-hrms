# JCI HRMS | Managing Director (MD)

Module-wise User Manual

Version 1.0 | 25 October 2026

## Getting started
Use the HRMS address supplied by your organisation. Sign in with your own account. Complete account activation or password setup when requested. Use Forgot Password if available; contact the account administrator if the account is locked or not linked to your employee record.

On the dashboard, open the Employee Workspace tiles for personal tasks. Many self-service functions appear as dashboard tiles rather than separate sidebar entries. Use the sidebar for administrative workspaces. A visible tab does not by itself authorize a decision: your assignment, office coverage, effective post and the record's current stage are checked when you act.

Before submitting anything, confirm employee code, dates, financial year or period, supporting documents and the selected record. Save the generated reference. Reopen the record after a successful action and confirm its status/history. A saved draft has not entered the approval queue.

Keep passwords private, use your own account for decisions, and sign out when finished. After a session timeout, sign in again and check whether the last action succeeded before repeating it.

## Role and module map
This manual covers Managing Director (MD) as an organisational authority. MD and D(F) are not literal application role codes in the current role catalogue. CMD and DIRECTOR are application roles, but those labels alone do not establish the effective MD/D(F) authority. Medical decisions require the resolved current post holder and the applicable office coverage.

| Module | Your task | Access condition |
|---|---|---|
| Employee self-service | Own leave, attendance, records, claims and declarations | Baseline USER and own-record eligibility |
| Medical reimbursement | MD approval after D(F) concurrence | Effective authority post, scope and valid sanction stage |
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

1. Inspect the Managing Director awaiting approval panel and select a Claim # from the available queue.
2. Verify claim number, employee code/name, bill status and the latest Sanction Version.
3. Review Gross Sanctioned, TDS and Net Payable. Check that net reconciles to gross less recorded deductions.
4. Review Admissibility & Evidence, comparing claimed amounts and HR-allowed amounts. Inspect the authorized supporting material available through the claim context; seek clarification if required evidence cannot be inspected.
5. Read Authority Decision History, including previous remarks and D(F) concurrence for the same current sanction version.
6. Confirm the claim is at your decision stage, within your authority and supported by the required preceding decisions. If a sanction is missing, there is nothing to concur or approve.

The MD panel also shows the current cutoff cycle month/year and the number approved in that cycle. Review the displayed cycle before deciding; do not assume a calendar or payroll cycle from the submission date.

## Medical reimbursement - record the decision
1. Select Managing Director: Approve for a supported positive decision, or Managing Director: Non-Approve for an adverse decision.
2. Enter Remarks. Remarks are mandatory for Non-Approve; state the specific deficiency and reference clearly. Positive-decision remarks are optional in this screen.
3. Review the selected action and current claim/version, then select Confirm. Use Cancel to leave the decision dialog without submitting.
4. Wait for Decision recorded. Reopen or refresh the claim and verify the new entry in Authority Decision History with your identity and time.
5. Confirm the queue/status has updated. If the request fails or the session expires, check history before trying again.

Only use your own authority controls even though the combined page displays controls for both posts. The application validates the actual authority holder and stage when the decision is submitted.

Your decision covers only the current sanction version. If Finance re-sanctions the claim, review the new version and record a fresh decision when routed. An earlier decision does not authorize the revised amount.

## Medical handoff and exceptions
After approval, the claim can proceed to the configured payment-handling stage when all readiness conditions are met. Disbursement staff prepare/authorize/reconcile payment under their own permissions. MD approval is not confirmation that the bank has paid the employee.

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
