from reportlab.lib.pagesizes import A4
from reportlab.lib import colors
from reportlab.lib.styles import getSampleStyleSheet, ParagraphStyle
from reportlab.lib.units import mm
from reportlab.platypus import SimpleDocTemplate, Table, TableStyle, Paragraph, Spacer, PageBreak
from reportlab.pdfbase.pdfmetrics import stringWidth
from pathlib import Path

out = Path(r'C:\Users\Saumyadeep\.codex\visualizations\2026\10\11\01a128bc-7164-7d32-86d3-92ba7b392079\ta_da_claim_bill_template.pdf')
out.parent.mkdir(parents=True, exist_ok=True)
styles = getSampleStyleSheet()
small = ParagraphStyle('small', parent=styles['Normal'], fontName='Helvetica', fontSize=7, leading=9)
cell = ParagraphStyle('cell', parent=small, alignment=1)
head = ParagraphStyle('head', parent=styles['Heading1'], alignment=1, fontSize=15, leading=18)
sub = ParagraphStyle('sub', parent=styles['Normal'], alignment=1, fontSize=10, leading=12)

def footer(canvas, doc):
    canvas.saveState(); canvas.setStrokeColor(colors.HexColor('#808080')); canvas.line(15*mm, 14*mm, 195*mm, 14*mm)
    canvas.setFont('Helvetica', 6.5)
    text = 'TA/DA Claim Bill: <Claim Bill No.>  Dated: <DD-MM-YYYY> | Generated from JCI HRMS | Downloaded by <Full Name>, <Designation>, <Place of Posting> | On <DD-MM-YYYY HH:MM:ZZ IST>'
    canvas.drawCentredString(A4[0]/2, 9*mm, text); canvas.restoreState()

doc=SimpleDocTemplate(str(out),pagesize=A4,rightMargin=12*mm,leftMargin=12*mm,topMargin=13*mm,bottomMargin=21*mm)
story=[Paragraph('THE JUTE CORPORATION OF INDIA LIMITED',head),Paragraph('TRAVELLING ALLOWANCE BILL',sub),Spacer(1,4*mm)]
story.append(Table([[Paragraph('<b>Headquarters:</b> &lt;Place of Posting&gt;',small),Paragraph('<b>Name:</b> &lt;Employee Name&gt;',small),Paragraph('<b>Designation:</b> &lt;Designation&gt;',small)], [Paragraph('<b>Pay:</b> &lt;Pay&gt;',small),Paragraph('<b>Claim Bill No.:</b> &lt;Claim Bill No.&gt;',small),Paragraph('<b>Month:</b> &lt;Month, Year&gt;',small)]],colWidths=[60*mm]*3,style=[('GRID',(0,0),(-1,-1),.35,colors.grey),('VALIGN',(0,0),(-1,-1),'MIDDLE'),('BACKGROUND',(0,0),(-1,-1),colors.HexColor('#F4F7F8')),('LEFTPADDING',(0,0),(-1,-1),4),('TOPPADDING',(0,0),(-1,-1),4),('BOTTOMPADDING',(0,0),(-1,-1),4)]))
story += [Spacer(1,4*mm), Paragraph('<b>Journey particulars</b>', styles['Heading3'])]
headers=['Departure station / date / time','Arrival station / date / time','Kind of journey','Class','Distance (KM)','Ticket / receipt no.','Fare (Rs.)','Mileage admissible','Rail connected','DA days','Purpose','Remarks']
rows=[[Paragraph(h,cell) for h in headers]]
for i in range(7): rows.append([Paragraph('&lt;Enter in HRMS&gt;',cell) for _ in headers])
journey=Table(rows,colWidths=[20*mm,20*mm,14*mm,10*mm,11*mm,16*mm,12*mm,16*mm,13*mm,10*mm,17*mm,21*mm],rowHeights=[11*mm]+[13*mm]*7,repeatRows=1)
journey.setStyle(TableStyle([('GRID',(0,0),(-1,-1),.3,colors.black),('BACKGROUND',(0,0),(-1,0),colors.HexColor('#E7ECEF')),('VALIGN',(0,0),(-1,-1),'MIDDLE')]))
story += [journey,Spacer(1,4*mm),Paragraph('<b>Overnight stays and accommodation</b>',styles['Heading3'])]
stay=Table([[Paragraph(x,cell) for x in ['Tour Location','Check-in / Check-out','Nights','Accommodation','Claimed amount (Rs.)','Supporting invoice']]]+[[Paragraph('&lt;Enter in HRMS&gt;',cell) for _ in range(6)] for __ in range(3)],colWidths=[32*mm,37*mm,17*mm,34*mm,30*mm,30*mm],rowHeights=[10*mm]+[12*mm]*3)
stay.setStyle(TableStyle([('GRID',(0,0),(-1,-1),.3,colors.black),('BACKGROUND',(0,0),(-1,0),colors.HexColor('#E7ECEF'))])); story += [stay,PageBreak()]
story += [Paragraph('<b>Claim summary</b>',styles['Heading3'])]
summary=[['Railway / Air / Steamer fare','<System calculated / claimed>'],['Incidental / seat-booking charges','<Claimed>'],['Road mileage','<System calculated>'],['Daily allowance','<System calculated / claimed>'],['Actual food / hotel expenses','<Claimed>'],['Total claim','<Total>'],['Less: TA advance received','<Advance>'],['Net claim','<Net payable>']]
tbl=Table([[Paragraph('<b>'+a+'</b>' if a in ['Total claim','Net claim'] else a,small),Paragraph(b,small)] for a,b in summary],colWidths=[90*mm,50*mm]); tbl.setStyle(TableStyle([('GRID',(0,0),(-1,-1),.35,colors.black),('BACKGROUND',(0,5),(-1,5),colors.HexColor('#E7ECEF')),('BACKGROUND',(0,7),(-1,7),colors.HexColor('#E7ECEF')),('LEFTPADDING',(0,0),(-1,-1),5),('TOPPADDING',(0,0),(-1,-1),5),('BOTTOMPADDING',(0,0),(-1,-1),5)])); story += [tbl,Spacer(1,5*mm)]
cert=['I actually travelled by air/rail in the class for which TA has been claimed.','I was not provided with conveyance by the Corporation for any road mileage claimed.','I was not provided with free board and lodging for days for which DA is claimed.','The journeys were performed in the interest of public service.','Original tickets, invoices and supporting approvals are enclosed with the signed printout.']
story += [Paragraph('<b>Employee certificates</b>',styles['Heading3'])] + [Paragraph(str(i+1)+'. '+x,small) for i,x in enumerate(cert)]
story += [Spacer(1,14*mm),Table([[Paragraph('Date: ____________________',small),Paragraph('Signature of employee: ______________________________',small)]],colWidths=[70*mm,110*mm]),Spacer(1,13*mm),Table([[Paragraph('HR Bill receipt / verification: ______________________________',small),Paragraph('Countersigning officer: ______________________________',small)]],colWidths=[90*mm,90*mm])]
doc.build(story,onFirstPage=footer,onLaterPages=footer)
