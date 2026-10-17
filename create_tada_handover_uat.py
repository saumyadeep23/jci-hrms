from docx import Document
from docx.shared import Inches, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.section import WD_SECTION, WD_ORIENT
from docx.enum.table import WD_TABLE_ALIGNMENT, WD_CELL_VERTICAL_ALIGNMENT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.enum.style import WD_STYLE_TYPE
from docx.enum.text import WD_BREAK
from pathlib import Path

OUT = r"C:\Users\Saumyadeep\.codex\visualizations\2026\10\11\01a128bc-7164-7d32-86d3-92ba7b392079\JCI_TADA_Handover_Policy_Engine_UAT.docx"

NAVY = "003366"
STEEL = "5B6B7A"
LIGHT_BLUE = "EAF2F8"
PALE = "F7F9FB"
BORDER = "D9D9D9"
WHITE = "FFFFFF"
BLACK = "000000"

doc = Document()
sec = doc.sections[0]
sec.top_margin = Inches(0.65); sec.bottom_margin = Inches(0.65)
sec.left_margin = Inches(0.72); sec.right_margin = Inches(0.72)

def shade(cell, color):
    tcPr = cell._tc.get_or_add_tcPr()
    shd = tcPr.find(qn('w:shd'))
    if shd is None:
        shd = OxmlElement('w:shd'); tcPr.append(shd)
    shd.set(qn('w:fill'), color)

def border(cell, color=BORDER):
    tcPr = cell._tc.get_or_add_tcPr()
    borders = tcPr.first_child_found_in('w:tcBorders')
    if borders is None:
        borders = OxmlElement('w:tcBorders'); tcPr.append(borders)
    for edge in ('top','left','bottom','right','insideH','insideV'):
        tag = qn('w:' + edge)
        el = borders.find(tag)
        if el is None:
            el = OxmlElement('w:' + edge); borders.append(el)
        el.set(qn('w:val'), 'single'); el.set(qn('w:sz'), '6'); el.set(qn('w:color'), color)

def set_cell_margin(cell, top=90, start=105, bottom=90, end=105):
    tc = cell._tc; tcPr = tc.get_or_add_tcPr()
    mar = tcPr.first_child_found_in('w:tcMar')
    if mar is None:
        mar = OxmlElement('w:tcMar'); tcPr.append(mar)
    for side, val in [('top',top),('start',start),('bottom',bottom),('end',end)]:
        node = mar.find(qn('w:' + side))
        if node is None:
            node = OxmlElement('w:' + side); mar.append(node)
        node.set(qn('w:w'), str(val)); node.set(qn('w:type'), 'dxa')

def set_repeat_table_header(row):
    trPr = row._tr.get_or_add_trPr(); el = OxmlElement('w:tblHeader'); el.set(qn('w:val'), 'true'); trPr.append(el)

def style_text(run, size=10.5, bold=False, color=BLACK, italic=False):
    run.font.name = 'Calibri'; run._element.rPr.rFonts.set(qn('w:ascii'), 'Calibri'); run._element.rPr.rFonts.set(qn('w:hAnsi'), 'Calibri')
    run.font.size = Pt(size); run.font.bold = bold; run.font.italic = italic; run.font.color.rgb = RGBColor.from_string(color)

styles = doc.styles
styles['Normal'].font.name = 'Calibri'; styles['Normal']._element.rPr.rFonts.set(qn('w:ascii'), 'Calibri'); styles['Normal']._element.rPr.rFonts.set(qn('w:hAnsi'), 'Calibri')
styles['Normal'].font.size = Pt(10.5)
styles['Normal'].paragraph_format.space_after = Pt(5)
styles['Normal'].paragraph_format.line_spacing = 1.08
for name, size, color in [('Title',16,BLACK), ('Heading 1',13,NAVY), ('Heading 2',11.5,STEEL)]:
    st = styles[name]; st.font.name = 'Calibri'; st._element.rPr.rFonts.set(qn('w:ascii'),'Calibri'); st._element.rPr.rFonts.set(qn('w:hAnsi'),'Calibri'); st.font.size = Pt(size); st.font.bold=True; st.font.color.rgb=RGBColor.from_string(color)
    st.paragraph_format.space_before = Pt(12 if name != 'Title' else 0); st.paragraph_format.space_after=Pt(6)

def footer(section):
    section.footer.is_linked_to_previous = False
    p = section.footer.paragraphs[0]; p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    r = p.add_run('JCI HRMS | TA/DA Claim Module | Handover and UAT Pack | Internal Use')
    style_text(r, 8, color=STEEL)

footer(sec)

def p(text='', style=None, align=None, before=0, after=5, bold_lead=None):
    par = doc.add_paragraph(style=style)
    if align is not None: par.alignment = align
    par.paragraph_format.space_before = Pt(before); par.paragraph_format.space_after = Pt(after)
    if bold_lead and text.startswith(bold_lead):
        r=par.add_run(bold_lead); style_text(r, 10.5, True)
        r=par.add_run(text[len(bold_lead):]); style_text(r, 10.5)
    else:
        r=par.add_run(text); style_text(r, 10.5)
    return par

def heading(text, level=1):
    par=doc.add_paragraph(style=f'Heading {level}')
    r=par.add_run(text); style_text(r, 13 if level==1 else 11.5, True, NAVY if level==1 else STEEL)
    return par

def bullet(text, level=0):
    par=doc.add_paragraph(style='List Bullet' if level==0 else 'List Bullet 2')
    par.paragraph_format.space_after=Pt(2)
    r=par.add_run(text); style_text(r,10.5)
    return par

def table(headers, rows, widths=None, font=9.2):
    t=doc.add_table(rows=1, cols=len(headers)); t.alignment=WD_TABLE_ALIGNMENT.CENTER; t.autofit=False
    h=t.rows[0]; set_repeat_table_header(h)
    for i, txt in enumerate(headers):
        c=h.cells[i]; shade(c,NAVY); border(c); set_cell_margin(c)
        if widths: c.width=Inches(widths[i])
        c.vertical_alignment=WD_CELL_VERTICAL_ALIGNMENT.CENTER
        pp=c.paragraphs[0]; pp.alignment=WD_ALIGN_PARAGRAPH.CENTER
        rr=pp.add_run(txt); style_text(rr,font,True,WHITE)
    for ix,row in enumerate(rows):
        cells=t.add_row().cells
        for i,txt in enumerate(row):
            c=cells[i]; border(c); set_cell_margin(c)
            if widths: c.width=Inches(widths[i])
            if ix%2==1: shade(c,PALE)
            c.vertical_alignment=WD_CELL_VERTICAL_ALIGNMENT.CENTER
            pp=c.paragraphs[0]; pp.alignment=WD_ALIGN_PARAGRAPH.LEFT
            rr=pp.add_run(str(txt)); style_text(rr,font)
    doc.add_paragraph().paragraph_format.space_after=Pt(1)
    return t

def visual_placeholder(text):
    t=doc.add_table(rows=1, cols=1); t.alignment=WD_TABLE_ALIGNMENT.CENTER; t.autofit=False
    c=t.cell(0,0); c.width=Inches(6.8); shade(c,LIGHT_BLUE); border(c,STEEL); set_cell_margin(c,180,180,180,180)
    pp=c.paragraphs[0]; pp.alignment=WD_ALIGN_PARAGRAPH.CENTER
    rr=pp.add_run('[INSERT SCREENSHOT: ' + text + ']'); style_text(rr,10,True,STEEL)
    doc.add_paragraph().paragraph_format.space_after=Pt(3)

def page_break(): doc.add_page_break()

# Cover
pp=doc.add_paragraph(); pp.alignment=WD_ALIGN_PARAGRAPH.CENTER; pp.paragraph_format.space_before=Pt(50)
r=pp.add_run('THE JUTE CORPORATION OF INDIA LIMITED'); style_text(r,14,True,NAVY)
pp=doc.add_paragraph(style='Title'); pp.alignment=WD_ALIGN_PARAGRAPH.CENTER
r=pp.add_run('TA DA Claim Module Handover Policy Engine Mapping and UAT'); style_text(r,16,True,BLACK)
pp=doc.add_paragraph(); pp.alignment=WD_ALIGN_PARAGRAPH.CENTER
r=pp.add_run('JCI HRMS | Executive Handover Pack for HR and Finance Establishment Sections'); style_text(r,11,False,STEEL)
doc.add_paragraph()
table(['Document attribute','Details'],[
    ['Document owner','Information Technology Department, JCI'],
    ['Business owners','Human Resources Department and Finance Establishment Section'],
    ['Module','Travel Allowance and Daily Allowance Claim Module'],
    ['Purpose','Operational handover, policy configuration mapping and User Acceptance Testing'],
    ['Document status','UAT and handover baseline - subject to approved JCI TA/DA policy and delegated financial powers'],
    ['Version','1.0'],
], [2.0,4.8])
p('Important governance note: This pack describes the configured HRMS control framework. Approved JCI TA/DA orders, circulars, delegation-of-powers instruments and Finance instructions remain the authoritative source for entitlement values and admissibility decisions.', bold_lead='Important governance note:')
page_break()

heading('1. Document Control and Executive Summary')
heading('1.1 Purpose',2)
p('This document hands over the TA/DA Claim Module to JCI HR and Finance/Establishment users. It explains what the module controls, how policy parameters are mapped to the system, the responsibilities at each approval stage, and the test evidence expected before production acceptance.')
heading('1.2 Module scope',2)
table(['In scope','Operational outcome'],[
 ['Employee claim preparation','A claimant records approved tour details, journey legs, overnight stays, supporting records and declarations.'],
 ['Policy-led calculation','The engine resolves the approved rate, city category and duration band, then stores a calculation snapshot with the submitted claim.'],
 ['Claim bill artifact','After submission, HRMS provides a downloadable A4 claim-bill PDF with a system-generated audit footer for print, signature and physical submission.'],
 ['HR custody checkpoint','HR Bill Section records physical receipt of the signed bill and original invoices/tickets before forwarding to Finance.'],
 ['Finance controls','Finance examines the frozen bill, records objections or approval, and uses the established disbursement route for payment processing.'],
], [2.0,4.8])
heading('1.3 Integration and handover objectives',2)
p('The module uses employee, designation, organisational posting and role data maintained in HRMS/PIMS. Its approved claim outcome is designed to provide auditable input to Payroll/Finance processes; it does not itself replace a bank payment gateway, accounting ledger or statutory record of expenditure. The handover objective is to establish accountable ownership of policy master data, operational workflow and UAT evidence before business rollout.')
heading('1.4 Executive decisions required before go live',2)
bullet('Approve the JCI TA/DA rate and entitlement masters, effective dates and authorised policy references.')
bullet('Nominate role holders for claimant, controlling, sanctioning, HR Bill Section and Finance/Disbursement responsibilities.')
bullet('Approve the UAT evidence, defect disposition and Fail-Closed Scope Freeze Declaration in Section 8.')

heading('2. Policy Configuration and TA DA Business Rule Engine')
heading('2.1 Configuration principle',2)
p('The module is configuration-led. Policy rates and caps must be maintained as effective-dated masters, not embedded in screens or claim forms. Any change must retain the approving authority, effective date, rule reference and audit trail. A submitted claim retains its calculation snapshot even when later policy rates change.')
heading('2.2 Entitlement slabs by grade or pay level',2)
table(['Policy domain','Master data / decision rule','System behaviour and control'],[
 ['Journey entitlement','Grade/pay level, tour nature, permitted mode, permitted class and route conditions.','Compares claimed mode/class with the active entitlement. Exceptions are flagged for declaration and approval; the policy master remains authoritative.'],
 ['Air, rail and road','Mode-specific limits, eligible class, distance/route attributes and ticket evidence requirements.','Journey leg captures itinerary and evidence reference. The claim bill presents the journey log; the approval chain reviews policy exceptions.'],
 ['Hotel room rent','Grade/pay level, city category and effective-dated daily room-rent cap.','Overnight-stay claim is compared against the resolved cap. Above-ceiling amount requires the configured declaration/evidence route.'],
 ['Food allowance / DA','Base rate, authorised percentage/duration band, city category and tour duration.','DA lines are calculated from linked tour location and duration, then retained in the calculation snapshot.'],
 ['Local conveyance','Approved local-tour rule, threshold/evidence requirement and effective date.','Local conveyance is shown separately in the claim summary and follows the applicable policy/evidence rule.'],
], [1.35,2.35,3.1])
heading('2.3 Tour linking and DA calculation engine',2)
p('A claim is expected to relate to an approved official tour order. The system records linked tour locations rather than relying on free-text city classification. City master data resolves the X, Y or Z category and the applicable rate rule. This prevents a claimant from selecting a more favourable city category manually.')
table(['Rule component','Configured interpretation','Expected system evidence'],[
 ['Tour order linkage','Prior approval is a prerequisite unless JCI authorises a documented emergency/ratification exception.','Tour/order reference, dates, purpose and approval trace.'],
 ['Absence duration','Duration bands are configured as less than 6 hours, 6 to 12 hours, and greater than 12 hours.','Claim day calculation and DA percentage/rate line.'],
 ['City classification','Linked city master carries the authorised X/Y/Z classification and effective policy mapping.','Read-only city class in the claim and calculation snapshot.'],
 ['DA calculation','Resolved base rate multiplied by applicable percentage for the duration band; grouped summary is displayed on the bill.','Line-level calculated amount and total reconciliation.'],
], [1.55,2.6,2.65])
heading('2.4 Approval and financial workflow',2)
table(['Stage','Accountable party','Control outcome'],[
 ['1. Claim preparation','Claimant','Completes claim, links tour/journey/stays, uploads evidence and submits declarations.'],
 ['2. Administrative review','Controlling Officer','Reviews official purpose, itinerary, evidence completeness and policy exceptions; recommends/returns as per JCI workflow.'],
 ['3. Sanction','Sanctioning Authority','Exercises delegated authority to sanction or return/reject the claim.'],
 ['4. Physical bill receipt','HR Bill Section','Records custody of signed printed claim bill and original supporting documents before Finance hand-off.'],
 ['5. Finance examination','Finance Bill Section','Examines the frozen bill and snapshot; records objection/return or Finance approval.'],
 ['6. Disbursement','Authorised Finance maker/checker','Uses the established disbursement controls to prepare and authorise payment.'],
], [1.3,1.7,3.8])

page_break()
heading('3. Government Guidelines and Statutory Compliance Matrix')
p('This matrix is a compliance mapping aid, not a substitute for JCI policy approval. Central Government references are used as a benchmark where adopted by JCI. JCI must validate the currently applicable circular, delegation and PSU-specific adaptation before changing a rate, cap or control.')
table(['Reference norm / control area','Benchmark expectation','JCI HRMS automated behaviour','Business owner acceptance evidence'],[
 ['Travel entitlement by pay level','Government travel rules establish class/mode entitlement by pay level for official journeys.','Effective-dated JCI entitlement master validates claimed journey mode/class and flags variance for approval.','Approved master export; test claim for entitled and non-entitled class.'],
 ['Ticket and invoice evidence','Reimbursement depends on admissible actual expenditure and supporting evidence under the governing policy.','Claim captures evidence metadata/documents and prints evidence references on the bill; HR records physical-original receipt.','Uploaded ticket/invoice test; HR physical receipt audit event.'],
 ['Hotel accommodation caps','Accommodation reimbursement is subject to applicable grade/pay and city/ceiling limits.','Overnight stay is checked against linked city-category cap; exception is explicitly declared and reviewable.','At-cap and over-cap UAT cases with correct exception handling.'],
 ['Daily allowance / subsistence','The applicable framework determines whether actuals or a rate-based package applies and how duration is treated.','JCI-configured DA rates use linked location, duration band and authorised percentage; calculations are snapshotted at submission.','Duration-band test cases and grouped DA total reconciliation.'],
 ['Advance adjustment','Any tour advance must be adjusted against admissible claim before final payment within the organisation-approved window.','Finance claim summary exposes advance deduction and net claim; payment control validates financial reconciliation.','Advance test with claim total, deduction and net payable.'],
 ['Audit and delegated approval','Public-sector expenditure requires traceable approval and delegated authority.','Role-controlled actions, immutable action history and frozen bill/snapshot support audit review.','Role test evidence and complete claim timeline.'],
], [1.45,1.65,2.5,1.7], 8.6)
p('Reference baseline for policy validation: Department of Expenditure TA Rules implementing Seventh CPC recommendations, including tour/training travel entitlement by pay level; and the Department of Expenditure/DoPT TA and related-matters instructions. JCI must apply its own approved policy where it differs from these benchmark instruments.')

heading('4. Key Functional and Technical Assumptions')
table(['Assumption','Operational treatment','Owner / decision required'],[
 ['Prior tour approval','A claim ordinarily relates to an approved tour order. Emergency or post-facto cases require a JCI-approved exception workflow and documented authority.','HR/Establishment'],
 ['Foreign tours and exchange rate','Foreign-tour reimbursement requires an approved currency, rate source, conversion date and evidence rule. Until configured, foreign-tour use should remain controlled or unavailable.','Finance and HR policy owners'],
 ['Document authenticity','The claimant remains responsible for truthful submission. The Controlling Officer verifies official necessity and documents; Finance/HR performs custody and financial checks.','Claimant, Controlling Officer, HR and Finance'],
 ['Bank and ledger integration','TA-05 records Finance examination and uses the established disbursement route. It does not itself initiate bank payment or post accounting entries.','Finance Systems / IT'],
 ['Master-data governance','City categories, rate slabs, pay/grade mapping and policy effective dates are maintained by authorised business owners with audit evidence.','HR and Finance policy administrators'],
 ['Time and date basis','All system events use server-controlled date/time; duration is derived from recorded itinerary/arrival/departure information.','IT and business owners'],
], [1.7,3.45,1.95])

heading('5. Role Based Access Control and Privilege Matrix')
p('The matrix describes functional privilege bands for UAT. Actual role-code grants in HRMS must remain aligned to the approved RBAC register and cannot be substituted by screen-level access alone.')
table(['Role','View','Apply / edit claim','Recommend','Sanction','Finance audit and payment','System administration'],[
 ['General Employee','Own claims only','Create, update draft, submit, view own status and bill','No','No','No','No'],
 ['Controlling Officer','Assigned/subordinate claims','No change to claimant facts; may return with comments','Yes','No','No','No'],
 ['Sanctioning Authority','Claims routed for authority','No change to claimant facts; may return/reject','May review','Yes, within delegated powers','No','No'],
 ['Finance / Accounts User','Finance-eligible claims','Finance notes / authorised financial actions only','Finance examination','Financial approval/payment as role grants permit','Yes, role-controlled','No'],
 ['System Admin','System configuration/audit access','No ordinary claim decision without separately assigned business role','No','No','No unless separately granted','RBAC, masters and audit administration'],
], [1.35,0.65,1.25,0.85,0.75,1.45,1.1], 8.2)

# Landscape UAT section
ls=doc.add_section(WD_SECTION.NEW_PAGE)
ls.orientation=WD_ORIENT.LANDSCAPE; ls.page_width=Inches(11.69); ls.page_height=Inches(8.27)
ls.top_margin=Inches(0.55); ls.bottom_margin=Inches(0.55); ls.left_margin=Inches(0.55); ls.right_margin=Inches(0.55)
footer(ls)
heading('6. Step by Step UAT Walkthrough and Test Script')
p('UAT is completed by nominated HR and Finance representatives using non-production test data. Each test must be supported by screenshots, claim/bill identifiers, audit-history evidence and a Pass, Fail or Blocked result. A failed control must not be accepted by workaround without recorded risk approval.')
heading('6.1 UAT execution protocol',2)
table(['Step','Action','Evidence'],[
 ['1','Confirm approved test policy rates, city masters, user roles and tour-order test data.','Master-data screenshot/export and named test users.'],
 ['2','Execute each case in order and retain the unique claim bill number.','Claim bill PDF, screen images and history extract.'],
 ['3','Log every variance, missing control, data issue or policy query in the shared tracker under Module: TA/DA.','Tracker row ID and owner.'],
 ['4','Retest resolved defects and update result/evidence.','Retest date, evidence and closure decision.'],
], [0.7,5.2,4.1], 8.8)
visual_placeholder('TA DA Claim Dashboard showing journey itinerary and auto calculated DA rates')

heading('6.2 UAT test cases',2)
uat_rows=[
 ['UAT-TADA-01','Employee Claim Creation with Bill Uploads and Entitlement Cap Validation','Approved tour order; claimant role; policy slab and X/Y/Z city master active; sample tickets/hotel invoice available.','1. Create claim and link tour details.\n2. Add journey legs and linked locations.\n3. Add overnight stay and hotel bill.\n4. Enter a within-cap claim, then test an above-cap value.\n5. Submit claim and download bill.','Claim uses linked city category and applicable rate. Within-cap amount proceeds. Above-cap amount is flagged and requires configured declaration/evidence. Submitted PDF and calculation snapshot reconcile.',''],
 ['UAT-TADA-02','Controlling Officer Review and Sanctioning Approval','Submitted employee claim; separate controlling and sanctioning test users; delegated authority configured.','1. Open routed claim as Controlling Officer.\n2. Review itinerary, documents and exception flag.\n3. Recommend or return with reason.\n4. Process recommended claim as Sanctioning Authority.','Only authorised users see actions. Return requires a reason and preserves history. Recommendation/sanction actions are time-stamped and visible in claim history.',''],
 ['UAT-TADA-03','Finance Advance Adjustment and Net Payable Calculation','HR-forwarded eligible claim; physical bill received/confirmed; a test advance amount available.','1. Open claim in Finance workspace.\n2. Verify frozen bill/snapshot.\n3. Record/verify advance adjustment through authorised Finance flow.\n4. Confirm net payable and payment hand-off.','Net payable equals approved claim less valid advance/deduction. Finance cannot alter submitted entitlement inputs or snapshot. Payment route follows maker-checker rules.',''],
 ['UAT-TADA-04','Edge Case Over entitlement Alert and Rejection Return Workflow','Claim with non-entitled mode/class or above-cap hotel/DA exception; users at reviewer/authority levels.','1. Submit exception claim.\n2. Confirm alert and evidence/declaration requirement.\n3. Return/reject with reason.\n4. Correct and resubmit if permitted.','System does not silently approve over-entitlement. Reason is mandatory where configured. Claimant receives readable status; history retains original exception and decision.',''],
]
table(['Test Case ID','Description','Pre-conditions','Execution Steps','Expected Result','HR Finance Observation\nPass Fail Blocked'],uat_rows,[0.9,1.45,2.1,2.5,2.5,1.35],7.7)
visual_placeholder('Claim Bill PDF with DA breakup physical submission footer and calculation summary')
visual_placeholder('HR physical bill receipt and Finance examination timeline')

# return portrait
ps=doc.add_section(WD_SECTION.NEW_PAGE)
ps.orientation=WD_ORIENT.PORTRAIT; ps.page_width=Inches(8.27); ps.page_height=Inches(11.69)
ps.top_margin=Inches(0.65); ps.bottom_margin=Inches(0.65); ps.left_margin=Inches(0.72); ps.right_margin=Inches(0.72)
footer(ps)
heading('7. Visual Reference and Screenshot Placeholders')
p('The following placeholders identify the minimum visual evidence to be attached during UAT. Screenshots must exclude unnecessary personal/bank information and should show the claim bill number, role context and result where practical.')
table(['Evidence ID','Required screenshot / evidence','Minimum visible proof'],[
 ['VR-01','Claim dashboard and itinerary','Claim bill number, journey legs, linked locations, duration/DA outcome.'],
 ['VR-02','Entitlement and exception validation','Within-cap or above-cap result, message/declaration and evidence field.'],
 ['VR-03','Claim bill PDF','A4 bill, DA grouped summary, totals, system audit footer and page numbering.'],
 ['VR-04','Approval history','Claimant, reviewer, sanctioning and time-stamped actions.'],
 ['VR-05','HR physical receipt','Received/pending status, recorded user, date/time and remarks.'],
 ['VR-06','Finance examination and payment hand-off','Frozen bill/snapshot, approval/return decision and payment workflow status.'],
], [0.75,3.1,3.25])
visual_placeholder('Finance workspace claim detail showing frozen bill and audit history')

heading('8. Shared Issue Tracker Workflow and Scope Freeze Sign Off')
heading('8.1 Shared issue tracker',2)
p('All UAT defects, data discrepancies, master-data corrections, workflow gaps and policy queries must be recorded directly in JCI_HRMS_Shared_Issue_Tracker.xlsx under Module: TA/DA. Issues communicated by email, chat or verbal discussion must be copied into the tracker before they are treated as accepted for resolution.')
table(['Required tracker field','Completion standard'],[
 ['Module','TA/DA'],
 ['Issue type','Defect, data discrepancy, policy query, enhancement or training/query'],
 ['Business impact','Describe effect on claimant, HR, Finance, payment or audit control.'],
 ['Reproduction evidence','Test case ID, claim bill number, screenshots and steps.'],
 ['Owner and target date','Named HR, Finance or IT owner with agreed date.'],
 ['Disposition','Open, under review, fixed, retest, accepted risk, deferred or rejected with reason.'],
], [2.0,5.1])
heading('8.2 Fail Closed Scope Freeze Declaration',2)
p('By signing below, the business and IT representatives confirm that only approved and tested TA/DA policy masters, roles, workflow paths and report/bill outputs will be enabled. Any unresolved defect that affects entitlement, approval authority, payment amount, evidence custody, audit history or data security is Fail-Closed: the affected function must remain unavailable until formally corrected, retested and approved. No manual workaround may be represented as system acceptance.')
heading('8.3 Formal sign off',2)
table(['Representative','Name and designation','Signature','Date','Comments / conditions'],[
 ['HR representative','','','',''],
 ['Finance / Establishment representative','','','',''],
 ['Information Technology representative','','','',''],
 ['Business process owner / authorised approver','','','',''],
], [1.4,1.8,1.15,0.75,1.65], 9)
p('Sign-off outcome:  ☐ Accepted for controlled go live    ☐ Accepted subject to listed conditions    ☐ Not accepted / rework required')

heading('Appendix A Policy Master Checklist',1)
table(['Master / register','Minimum approval and data fields','Go-live check'],[
 ['TA/DA rate master','Policy reference, rate/cap, grade/pay mapping, city class, effective-from/to, approving authority.','Active values reviewed by HR and Finance.'],
 ['City classification master','City, State, X/Y/Z class, effective dates, source/approver.','Claim location lookup returns intended classification.'],
 ['Entitlement master','Mode/class by grade/pay, special conditions, evidence/exception rule.','Entitled and non-entitled test journeys completed.'],
 ['Role and delegation register','User, role, organisation scope, delegated authority and validity dates.','Maker-checker conflicts reviewed and removed.'],
 ['Document/evidence checklist','Ticket, invoice, declaration and physical-bill requirements by claim type.','HR receipt checkpoint verified.'],
], [1.55,3.55,2.05])

doc.core_properties.title = 'TA DA Claim Module Handover Policy Engine Mapping and UAT'
doc.core_properties.subject = 'JCI HRMS TA DA Claim Module'
doc.core_properties.author = 'The Jute Corporation of India Limited'
Path(OUT).parent.mkdir(parents=True, exist_ok=True)
doc.save(OUT)
print(OUT)
