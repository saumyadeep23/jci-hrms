from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_CELL_VERTICAL_ALIGNMENT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.enum.section import WD_SECTION
from docx.enum.style import WD_STYLE_TYPE
from pathlib import Path

OUT = Path(r"E:\jci-hrms-dev-env\JCI_HRMS_CPF_Trust_Handover_Policy_Engine_UAT.docx")
NAVY, STEEL, PALE, BORDER = '003366', '5B6770', 'EAF0F5', 'D9D9D9'

def shade(cell, fill):
    tcPr = cell._tc.get_or_add_tcPr(); shd = OxmlElement('w:shd'); shd.set(qn('w:fill'), fill); tcPr.append(shd)
def borders(cell, color=BORDER):
    tcPr = cell._tc.get_or_add_tcPr(); bd = OxmlElement('w:tcBorders')
    for edge in ('top','left','bottom','right','insideH','insideV'):
        e=OxmlElement('w:'+edge); e.set(qn('w:val'),'single'); e.set(qn('w:sz'),'6'); e.set(qn('w:color'),color); bd.append(e)
    tcPr.append(bd)
def set_repeat(row):
    trPr=row._tr.get_or_add_trPr(); el=OxmlElement('w:tblHeader'); el.set(qn('w:val'),'true'); trPr.append(el)
def set_cell_margin(cell, top=90, start=100, bottom=90, end=100):
    tc=cell._tc; tcPr=tc.get_or_add_tcPr(); mar=tcPr.first_child_found_in('w:tcMar')
    if mar is None: mar=OxmlElement('w:tcMar'); tcPr.append(mar)
    for side,val in [('top',top),('start',start),('bottom',bottom),('end',end)]:
        node=mar.find(qn('w:'+side))
        if node is None: node=OxmlElement('w:'+side); mar.append(node)
        node.set(qn('w:w'),str(val)); node.set(qn('w:type'),'dxa')
def fmt_run(run, size=10.5, bold=False, color='000000'):
    run.font.name='Calibri'; run._element.rPr.rFonts.set(qn('w:ascii'),'Calibri'); run._element.rPr.rFonts.set(qn('w:hAnsi'),'Calibri'); run.font.size=Pt(size); run.bold=bold; run.font.color.rgb=RGBColor.from_string(color)
def write_cell(cell,text,header=False,center=False):
    cell.text=''; p=cell.paragraphs[0]; p.alignment=WD_ALIGN_PARAGRAPH.CENTER if center else WD_ALIGN_PARAGRAPH.LEFT
    r=p.add_run(text); fmt_run(r,9.1,header,'FFFFFF' if header else '000000'); p.paragraph_format.space_after=Pt(0); p.paragraph_format.line_spacing=1.05
    cell.vertical_alignment=WD_CELL_VERTICAL_ALIGNMENT.CENTER; set_cell_margin(cell); borders(cell)
    if header: shade(cell,NAVY)
def table(doc, headers, rows, widths=None):
    t=doc.add_table(rows=1, cols=len(headers)); t.alignment=WD_TABLE_ALIGNMENT.CENTER; t.style='Table Grid'; t.autofit=False
    for i,h in enumerate(headers):
        write_cell(t.rows[0].cells[i],h,True,True)
        if widths: t.rows[0].cells[i].width=Inches(widths[i])
    set_repeat(t.rows[0])
    for ri,row in enumerate(rows):
        cells=t.add_row().cells
        for i,val in enumerate(row):
            write_cell(cells[i],str(val),False, i in (0,len(row)-1) and len(str(val))<30)
            if widths: cells[i].width=Inches(widths[i])
            if ri%2==1: shade(cells[i],PALE)
    doc.add_paragraph().paragraph_format.space_after=Pt(2)
    return t
def p(doc,text='',boldlead=None):
    para=doc.add_paragraph(); para.paragraph_format.space_after=Pt(5); para.paragraph_format.line_spacing=1.12
    if boldlead and text.startswith(boldlead):
        r=para.add_run(boldlead); fmt_run(r,10.5,True); r=para.add_run(text[len(boldlead):]); fmt_run(r)
    else: fmt_run(para.add_run(text))
    return para
def heading(doc,text,level=1):
    para=doc.add_paragraph(style='Heading '+str(level)); para.paragraph_format.space_before=Pt(12 if level==1 else 8); para.paragraph_format.space_after=Pt(5)
    r=para.add_run(text); fmt_run(r,13 if level==1 else 11.5,True,NAVY if level==1 else STEEL); return para
def bullet(doc,text):
    para=doc.add_paragraph(style='List Bullet'); para.paragraph_format.space_after=Pt(2); fmt_run(para.add_run(text)); return para
def screenshot(doc,text):
    t=doc.add_table(rows=1,cols=1); t.alignment=WD_TABLE_ALIGNMENT.CENTER; c=t.cell(0,0); shade(c,'F2F2F2'); borders(c,STEEL); write_cell(c,text,False,False); c.paragraphs[0].runs[0].font.italic=True; c.paragraphs[0].runs[0].font.color.rgb=RGBColor.from_string(STEEL)
    doc.add_paragraph().paragraph_format.space_after=Pt(4)

doc=Document(); sec=doc.sections[0]; sec.top_margin=Inches(.68); sec.bottom_margin=Inches(.65); sec.left_margin=Inches(.72); sec.right_margin=Inches(.72)
styles=doc.styles
styles['Normal'].font.name='Calibri'; styles['Normal']._element.rPr.rFonts.set(qn('w:ascii'),'Calibri'); styles['Normal'].font.size=Pt(10.5)
for name,size,color in [('Title',16,'000000'),('Heading 1',13,NAVY),('Heading 2',11.5,STEEL)]:
    st=styles[name]; st.font.name='Calibri'; st._element.rPr.rFonts.set(qn('w:ascii'),'Calibri'); st.font.size=Pt(size); st.font.bold=True; st.font.color.rgb=RGBColor.from_string(color)
footer=sec.footer.paragraphs[0]; footer.alignment=WD_ALIGN_PARAGRAPH.CENTER; fmt_run(footer.add_run('JCI HRMS - CPF Trust | Controlled Handover and UAT Document'),8.5,False,STEEL)

title=doc.add_paragraph(style='Title'); title.alignment=WD_ALIGN_PARAGRAPH.CENTER; fmt_run(title.add_run('CPF Trust'),16,True,'000000')
sub=doc.add_paragraph(); sub.alignment=WD_ALIGN_PARAGRAPH.CENTER; fmt_run(sub.add_run('Executive Handover Policy Engine Mapping and User Acceptance Testing'),12,True,NAVY)
sub2=doc.add_paragraph(); sub2.alignment=WD_ALIGN_PARAGRAPH.CENTER; fmt_run(sub2.add_run('Jute Corporation of India Limited | Internal HRMS'),10.5,False,STEEL)
doc.add_paragraph('')
table(doc,['Document Attribute','Control Detail'],[
['Document owner','HR Department, CPF Trust and Finance Accounts Section'],['Version','1.0 - UAT and Handover Baseline'],['Classification','Internal - Controlled'],['Audience','HR Officers, CPF Trust Trustees, Finance Accounts Officers and authorised IT representatives'],['Effective point','Post-UAT sign-off and approved production release'],['Related systems','PIMS, ALMS, Payroll, Finance and EPFO reporting interface']], [1.8,5.4])

heading(doc,'1 Document Control and Executive Summary')
p(doc,'This document provides the business-operational handover, policy-engine map and User Acceptance Testing (UAT) baseline for the CPF Trust module in the JCI HRMS, covering Employee Provident Fund (EPF) and Contributory Provident Fund (CPF) processes. It is written for business owners and trustees who must validate outcomes, controls and statutory reporting without needing technical system knowledge.')
p(doc,'The module manages subscriber identity, payroll-linked deductions, employer contribution allocation, CPF ledger posting, advances and refundable loans, interest crediting, statutory outputs, and audit evidence. It integrates with PIMS for employee master data, ALMS for attendance and loss-of-pay inputs, Payroll for wage and deduction finalisation, and Finance for payment authorisation, accounting and reconciliation.')
p(doc,'Handover objective: establish a single, controlled method for applying approved policy, confirming payroll-to-ledger completeness, approving member transactions, producing returns, resolving exceptions and formally accepting the module into business operation.', 'Handover objective:')
table(doc,['Integration','Business Input','Module Outcome','Business Control'],[
['PIMS','Employee identity, appointment, UAN, CPF/EPF membership','Subscriber profile and eligibility','HR validates identity and membership status'],['ALMS','Attendance, LWP/LOP and cut-off status','Pro-rated PF wage basis','Payroll cut-off reconciliation'],['Payroll','Final wage, VPF, deductions and recovery amounts','Monthly contribution and loan posting','Payroll finalisation is the posting trigger'],['Finance','Payment approval, challan/accounting reference','Disbursement and accounting evidence','Finance confirms payment and reconciliation']], [1.0,1.55,2.35,2.3])

heading(doc,'2 Policy Configuration and EPF CPF Business Rule Engine')
heading(doc,'2.1 Contribution slabs and calculation controls',2)
p(doc,'The engine must apply the approved payroll wage definition for PF. It must calculate statutory employee contribution at 12 percent of eligible PF wages, maintain a separately identified Voluntary Provident Fund (VPF) amount where elected, and calculate employer contribution at the approved matching rate. Policy parameters must be date-effective and may only be changed by authorised administrators following written HR/Trust approval.')
table(doc,['Rule Component','Configured Policy','Control and Expected System Behaviour'],[
['Employee statutory contribution','12% of eligible PF wage','Calculate on approved, pro-rated PF wage; round according to approved payroll rounding rule; retain calculation audit trail.'],['VPF','Subscriber elected additional contribution','Accept only within employer-approved payroll limits; never reduce statutory 12%; display separately in payslip and ledger.'],['Employer contribution','Matching contribution at policy rate','Calculate independently from employee/VPF deduction; allocate EPS and employer EPF balance as applicable.'],['Effective dating','Policy version by effective period','Do not recalculate closed payroll periods unless an approved correction run is raised.'],['Exception management','Missing wage, UAN, eligibility or cut-off error','Block automatic posting and route to HR exception queue with reason.']], [1.55,1.7,3.95])
heading(doc,'2.2 Approval hierarchy',2)
table(doc,['Stage','Responsible Role','Decision and Evidence','System Status'],[
['1 Application','Subscriber','Submits advance/loan application with purpose, amount and supporting proof','Submitted'],['2 Verification','HR Dealing Assistant','Confirms service, membership, documents, wage/ledger basis and eligibility','Verified / Returned'],['3 Sanction','CPF Trust Secretary or authorised HR Officer','Approves, rejects or revises sanctioned amount under delegated powers','Sanctioned / Rejected'],['4 Disbursement','Finance Approver','Confirms payment authority, transaction reference and accounting entry','Paid / Closed']], [1.1,1.45,3.35,1.3])
p(doc,'Segregation of duties is mandatory: the subscriber cannot verify or sanction their own request; the initiating HR user cannot be the final sanctioner where the same transaction is concerned; and Finance may not disburse an unsanctioned item.')

heading(doc,'3 Key Functional and Technical Assumptions')
table(doc,['Assumption','Business Meaning','Validation or Owner'],[
['Single UAN identity','One active subscriber record is mapped to one valid UAN. Duplicate UAN, absent UAN or conflicting identity blocks EPFO output until resolved.','HR master-data owner'],['ALMS cut-off synchronisation','Only attendance approved by the agreed monthly ALMS cut-off is used in payroll/PF calculation. Late corrections use an approved adjustment cycle.','ALMS and Payroll owners'],['CBT annual interest rate','The annual EPF interest rate is loaded only after applicable CBT/EPFO authorisation and internal approval. It is effective-dated and auditable.','CPF Trust / authorised admin'],['Proof verification onus','Evidence for advances, eligibility and exception corrections is verified by HR/CPF Trust; the system records the decision but does not replace business scrutiny.','HR / Trust'],['Closed-period integrity','Finalised payroll and posted ledgers are protected from casual edits. Corrections require authorised adjustment entries and an audit reason.','HR, Finance and IT'],['Master-data precedence','PIMS remains the source of truth for employee status and core identity; downstream copies must be reconciled.','HR']], [1.6,3.7,1.9])

heading(doc,'4 Attendance ALMS and Payroll Bridging Engine')
p(doc,'Each monthly payroll cycle consumes ALMS-approved Loss of Pay (LOP) or Leave Without Pay (LWP) data. The bridge must retain the source period, cut-off version, employee identifier, approved payable days and exception reason. This prevents manual attendance changes from silently changing provident fund calculations after payroll closure.')
heading(doc,'4.1 Pro-rating method',2)
p(doc,'Indicative wage formula: PF Wage for Month = Approved Monthly PF Wage × Payable Days / Calendar or Payroll Days, using the denominator approved in the payroll policy for that wage period. Employee PF = PF Wage × 12%; Employer Total = PF Wage × 12%; EPS = eligible portion subject to statutory ceiling and higher-pension rule; Employer EPF Balance = Employer Total minus EPS. The system must retain both source values and calculated values.')
table(doc,['Event','Bridge Rule','Posting Result'],[
['ALMS attendance cut-off approved','Load payable days and LWP/LOP into payroll staging; lock source reference','Pro-rated PF wage basis available'],['Payroll finalised','Validate wage, employee contribution, VPF, employer share and recovery values','Monthly subscriber ledger posting is created automatically'],['Posting exception','Identify missing UAN, invalid wage, duplicate period or unmatched employee','No financial posting; exception appears in HR work queue'],['Correction after finalisation','Create authorised payroll/PF adjustment with reference to original period','Separate adjustment entry, never overwrite original audit trail']], [1.45,3.3,2.45])

heading(doc,'5 Pension Scheme EPS Handling Engine')
p(doc,'For eligible EPF members, the employer 12 percent contribution is split between EPS and employer EPF. The EPS portion is 8.33 percent subject to the statutory wage ceiling of Rs. 15,000 unless the employee is covered under a valid higher-pension arrangement supported by authorised records. The balance of the employer contribution is credited to the applicable employer EPF/CPF Trust ledger. Employee contribution and VPF do not form part of EPS.')
table(doc,['Scenario','Illustrative Calculation','Expected Ledger Treatment'],[
['PF wage Rs. 12,000','Employer total: Rs. 1,440; EPS: 8.33% of Rs. 12,000 = Rs. 1,000 (subject to rounding); balance Rs. 440','EPS mapped to statutory pension output; employer balance to EPF/CPF ledger.'],['PF wage Rs. 20,000; standard ceiling','Employer total: Rs. 2,400; EPS: 8.33% of Rs. 15,000 = Rs. 1,250; balance Rs. 1,150','Ceiling enforced; ECR and ledger reflect split.'],['Higher pension approved','EPS uses actual eligible wage per documented approval and policy configuration','System requires valid approval flag and audit evidence.'],['Not EPS eligible','No EPS allocation','Employer contribution is credited under applicable EPF/CPF employer ledger rule.']], [1.5,3.05,2.65])

heading(doc,'6 PF Loan and Advance Handling Engine')
p(doc,'The module supports controlled processing of non-refundable advances and refundable loans. Eligibility, purpose, documentary proof, service conditions, balances, sanction limits and approval authority must be parameterised in the rule engine. The sanctioned amount must never exceed the lesser of statutory/policy cap, available balance and the authorised sanction amount.')
table(doc,['Transaction Type','Purpose and Rule Area','Required Controls'],[
['Non-refundable advance','Housing','Validate approved purpose, prescribed service/eligibility condition, documentary proof, balance availability and policy cap.'],['Non-refundable advance','Medical','Validate eligible medical ground, required proof/medical declaration, policy cap and approval routing.'],['Non-refundable advance','Marriage / Education','Validate relationship/education eligibility, service requirement, proof and maximum permitted withdrawal.'],['Refundable loan','Approved advances requiring recovery','Generate EMI schedule: principal, instalment count, first recovery month, balance and final instalment adjustment.'],['Recovery exceptions','Resignation, unpaid month, excess recovery or reversal','Hold/adjust through approved finance workflow; preserve schedule and transaction history.']], [1.35,2.2,3.65])
p(doc,'For a refundable loan, the recovery schedule must be created only after sanction and before Finance disbursement. Each payroll month posts the scheduled recovery to the subscriber ledger; skipped or insufficient payroll recovery is reported as an exception for HR/Finance action.')

heading(doc,'7 Role Based Access Control and Privilege Matrix')
table(doc,['Role','View','Initiate','Verify','Sanction','Trust Admin'],[
['Subscriber','Own profile, passbook, applications and status','Own VPF election and eligible advance/loan applications','No','No','No'],['HR Dealing Assistant','Assigned subscriber data, queues and reports','Correction/adjustment requests and HR workflow actions','Yes - documents, membership and eligibility','No','No'],['CPF Trust Secretary','Trust dashboards, applications and audit ledgers','Trust queries and authorised adjustment requests','May review escalation evidence','Yes - within delegated authority','Limited policy approval workflow; no unrestricted system setup'],['Finance Approver','Sanctioned payment queue, schedules and finance reports','Payment reference and disbursement action','Payment and accounting evidence','Payment authorisation only; not policy sanction','No'],['System Admin','Configuration and audit access as authorised','Controlled technical configuration','No business verification','No business sanction','Yes - parameters, roles, integration monitoring; no self-approval of business transactions']], [1.45,0.75,0.85,0.85,0.85,1.35])
p(doc,'The access matrix is a minimum baseline. User provisioning, role amendment and de-provisioning require documented HR/Trust authority. Quarterly access review should confirm that active users, delegated approvers and segregation-of-duties restrictions remain appropriate.')

heading(doc,'8 Reports and Statutory Returns Included')
table(doc,['Report or Return','Purpose and Minimum Content','Primary Owner'],[
['EPFO ECR text file','Monthly statutory upload output: UAN, wages, employee contribution, employer EPF/EPS allocation and applicable fields; reject invalid mandatory data before generation.','HR Payroll / authorised EPFO operator'],['Monthly CPF Schedule','Subscriber-wise opening, monthly deductions, employer share, loans/advances, recoveries and closing balance.','CPF Trust / Finance'],['Form 23 Annual Passbook','Annual subscriber statement of opening balance, monthly credits/debits, interest and closing balance.','CPF Trust / HR'],['Form 19 and Form 10C support output','Settlement/claim support details where applicable; subject to current statutory process and approval.','HR / EPFO operator'],['Broadsheet','Control ledger reconciling subscriber totals, payroll totals, bank/finance totals and unexplained differences.','Finance / CPF Trust'],['Interest Credit Statement','Annual interest rate, period, eligible balance, credit amount, approvals and posting totals.','CPF Trust / Finance'],['Audit trail and exception register','User, timestamp, before/after value, approval status, source reference and correction reason.','HR / IT audit support']], [1.6,4.2,1.4])

heading(doc,'9 Step by Step UAT Walkthrough and Test Script')
p(doc,'UAT is the business confirmation that configured policy produces correct operational and statutory outcomes. Execute each test using representative non-production records or approved masked data. Attach evidence, record the outcome in the observation column, and log every discrepancy in the shared issue tracker before sign-off.')
heading(doc,'9.1 UAT execution rules',2)
bullet(doc,'Use an agreed UAT month with known ALMS attendance, payroll values, UANs and authorised test users.')
bullet(doc,'Retain screenshots, exported reports, calculation sheets and approval references as test evidence.')
bullet(doc,'A Failed or Blocked result cannot be closed by verbal agreement; it requires an issue tracker entry, owner, target date and retest evidence.')
bullet(doc,'Do not use production payments or live statutory filing credentials during UAT unless separately authorised.')

def uat(title, row, shot):
    heading(doc,title,2); table(doc,['Test Case ID','Description','Pre-conditions','Execution Steps','Expected Result','HR/Trust Observation (Pass/Fail/Blocked)'],[row],[.72,1.15,1.45,2.25,1.55,.95]); screenshot(doc,shot)
uat('9.2 UAT-EPF-01 Monthly Payroll Ingestion and EPF Wage Pro-rating',[
'UAT-EPF-01','Validate ALMS LWP/LOP ingestion, pro-rated PF wage and automatic ledger posting.','Test subscriber has active UAN, PF eligibility, approved monthly PF wage, ALMS payable-day record and payroll access.','1. Approve attendance cut-off in ALMS. 2. Import/synchronise to payroll staging. 3. Confirm payable days and LWP/LOP. 4. Finalise payroll. 5. Open subscriber PF ledger and payroll calculation.','PF wage follows approved formula; 12% employee deduction and employer amount are correct; VPF is separately shown; one monthly ledger entry is posted with source-period reference.',''], '[INSERT SCREENSHOT: Payroll to PF bridge - showing payable days, LWP/LOP, PF wage, employee 12%, VPF and posting status]')
uat('9.3 UAT-EPF-02 Pension EPS Split and Statutory Cap Validation',[
'UAT-EPF-02','Validate employer 12% split, EPS 8.33% cap at Rs. 15,000 and higher-pension control.','Create one standard-ceiling subscriber with PF wage above Rs. 15,000 and one approved higher-pension subscriber; payroll is ready for calculation.','1. Calculate payroll for both subscribers. 2. Review employer contribution breakup. 3. Confirm standard record EPS is capped. 4. Confirm higher-pension record requires approval flag. 5. Compare ledger and ECR preview.','Standard case EPS does not exceed 8.33% of Rs. 15,000; employer balance is correct. Higher-pension calculation uses actual approved wage only with valid approval. ECR preview matches ledger.',''], '[INSERT SCREENSHOT: Employer contribution breakup - showing total employer 12%, EPS allocation, wage ceiling and employer EPF balance]')
uat('9.4 UAT-EPF-03 PF Advance Application and Limit Enforcement',[
'UAT-EPF-03','Validate non-refundable advance workflow, eligibility checks, sanction cap and refund/loan recovery schedule where applicable.','Subscriber has sufficient service/balance, sample supporting proof, authorised HR verifier, sanctioner and Finance user.','1. Submit Housing/Medical/Marriage/Education application. 2. Attach proof. 3. HR verifies. 4. Attempt amount above cap. 5. Submit eligible amount. 6. Sanction and send to Finance. 7. For refundable loan, inspect generated EMI schedule.','Over-cap request is prevented or returned with clear reason. Eligible request follows all stages. Finance sees only sanctioned item. Loan schedule shows principal, instalments, first recovery month and balance.',''], '[INSERT SCREENSHOT: PF advance workflow - showing application, evidence, verification, sanction amount, Finance status and EMI schedule]')
uat('9.5 UAT-EPF-04 EPFO ECR Text File and Annual Passbook Generation',[
'UAT-EPF-04','Validate statutory ECR output, validation errors, Monthly CPF Schedule and annual passbook.','At least one finalised month; one subscriber with valid UAN and one deliberately invalid/missing mandatory item for negative validation; interest test data available.','1. Generate ECR preview. 2. Confirm invalid record is flagged. 3. Correct/reprocess authorised record. 4. Export ECR text file. 5. Produce CPF Schedule. 6. Run annual interest credit in test period. 7. Generate Form 23 annual passbook.','ECR generation blocks/identifies mandatory-data errors; final file contains valid subscriber values. CPF Schedule reconciles to ledger. Annual passbook shows opening, monthly transactions, interest and closing balance.',''], '[INSERT SCREENSHOT: Subscriber PF Passbook Dashboard - showing monthly contributions, employer share, EPS split and interest]')

heading(doc,'10 Visual Reference and Screenshot Placeholders')
p(doc,'The following evidence must be captured during UAT and retained with the completed test script. Use masked subscriber data where documents are shared outside the authorised UAT group.')
table(doc,['Evidence ID','Screen or Output Required','Purpose'],[
['VIS-01','Subscriber PF Passbook Dashboard','Confirms monthly credits, employee share, employer share, EPS split, interest and closing balance.'],['VIS-02','ALMS to Payroll Bridge Summary','Confirms payable days, LWP/LOP source and pro-rated PF wage.'],['VIS-03','Advance Approval Timeline','Confirms application, HR verification, sanction and Finance payment segregation.'],['VIS-04','EPFO ECR Validation and Export','Confirms rejection handling and final file availability.'],['VIS-05','Monthly CPF Schedule and Broadsheet','Confirms reconciliation between payroll, subscriber ledger and finance totals.']], [1.0,3.25,2.95])

heading(doc,'11 Shared Issue Tracker Workflow and Scope Freeze Sign Off')
p(doc,'All UAT defects, data discrepancies, reconciliation breaks, policy interpretation questions and access-control concerns must be logged directly in JCI_HRMS_Shared_Issue_Tracker.xlsx under Module: CPF Trust. Each item must state the UAT case, subscriber/test reference (masked where needed), observed result, expected result, evidence link or attachment, severity, assigned owner, target date and retest outcome.')
table(doc,['Workflow Step','Required Action','Exit Criterion'],[
['Log','UAT participant enters issue under Module: EPF/CPF with evidence.','Unique issue reference created.'],['Triage','HR/Trust/Finance/IT classify as defect, data issue, policy query or training clarification.','Owner and resolution path agreed.'],['Resolve','Assigned owner corrects configuration, data or process documentation under change control.','Resolution evidence attached.'],['Retest','Original reporter or nominated business tester repeats affected UAT case.','Pass result recorded or issue reopened.'],['Freeze','Steering group reviews all open items and explicitly approves scope disposition.','No unresolved critical/high-impact item remains unless formally deferred with risk acceptance.']], [1.15,3.8,2.25])
heading(doc,'11.1 Fail Closed Scope Freeze Declaration',2)
p(doc,'By signing below, the representatives confirm that the EPF/CPF module has been tested against the agreed scope and that no unresolved item may be treated as implicitly accepted. Any unresolved material defect, data discrepancy or policy decision must either be closed with retest evidence or recorded as an explicitly approved deferral with owner, target date, operational workaround and risk acceptance. No production scope expansion, policy change or transaction bypass is permitted after scope freeze without a documented change request and authorised approval.', 'By signing below,')
table(doc,['Representative Group','Name and Designation','Signature','Date','Sign Off Statement'],[
['HR Department','____________________________','________________','____________','Business process and HR policy acceptance'],['CPF Trust Board','____________________________','________________','____________','Trust governance and ledger/interest acceptance'],['Finance and Accounts','____________________________','________________','____________','Payment, accounting and reconciliation acceptance'],['IT Representative','____________________________','________________','____________','Configuration, integration and support handover acceptance']], [1.35,1.8,1.15,.85,2.15])
p(doc,'Scope Freeze Decision:  [  ] Accepted for production  [  ] Accepted with approved deferrals  [  ] Not accepted - remediation required')

heading(doc,'Appendix A Operational Handover Checklist')
table(doc,['Control Area','Handover Confirmation','Owner Initials'],[
['Master data','UAN duplicate and missing-UAN exception list reviewed; PIMS mapping reconciled.',''],['Policy parameters','Contribution rates, EPS ceiling, VPF bounds, loan/advance limits and effective dates approved.',''],['Interfaces','ALMS, Payroll and Finance reconciliation file/sample accepted; error queues assigned.',''],['Roles','Users provisioned per RBAC matrix; delegations and de-provisioning process confirmed.',''],['Reports','ECR, CPF Schedule, Form 23, Broadsheet and Interest Credit Statement samples accepted.',''],['Support','Issue tracker, escalation contacts, UAT evidence location and monthly operating calendar communicated.','']], [1.5,4.65,.9])

doc.core_properties.title='JCI HRMS CPF Trust Handover Policy Engine and UAT'
doc.core_properties.subject='Executive handover and acceptance document'
doc.core_properties.author='The Jute Corporation of India Limited'
doc.save(OUT)
print(OUT)
