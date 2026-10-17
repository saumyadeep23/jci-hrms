from reportlab.lib.pagesizes import landscape, A4
from reportlab.pdfgen.canvas import Canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.lib.units import mm

pdfmetrics.registerFont(TTFont('ArialUnicode', r'C:\Windows\Fonts\arial.ttf'))
pdf='output/pdf/ta-da-claim-bill-official-layout-sample.pdf'; w,h=landscape(A4); c=Canvas(pdf,pagesize=(w,h))
def text(x,y,s,size=7,b=False): c.setFont('ArialUnicode',size); c.drawString(x,y,s)
def footer(p): text(10,12,'TA/DA Claim Bill: TADA-CLAIM/2026/000001  |  Dated: 11-10-2026  |  Generated from JCI HRMS  |  Downloaded by Sample Employee, Assistant Manager, Kolkata Regional Office  |  On 11-10-2026 12:00:00 IST',4.4); text(w-42,12,'Page '+str(p),7)
def title():
 c.setFont('Helvetica-Bold',14);c.drawCentredString(w/2,h-18*mm,'THE JUTE CORPORATION OF INDIA LIMITED');c.setFont('Helvetica-Bold',13);c.drawCentredString(w/2,h-25*mm,'TRAVELLING ALLOWANCE BILL')
 text(12*mm,h-35*mm,'Headquarters / place of posting: Kolkata Regional Office',8);text(95*mm,h-35*mm,'Name: Sample Employee',8);text(157*mm,h-35*mm,'Designation: Assistant Manager',8);text(230*mm,h-35*mm,'Pay: As per employee record',8)
 text(12*mm,h-42*mm,'Claim Bill No.: TADA-CLAIM/2026/000001    Submission date: 11-10-2026    Month: October 2026',8)
title(); y=h-53*mm; widths=[x*.9 for x in [22,14,12,22,14,12,19,14,17,23,17,16,16,19,18,24,24]]; headers=['DEP\nSTN','DATE','HR','ARR\nSTN','DATE','HR','KIND OF\nJOURNEY','CLASS','DIST\nKM','TICKET /\nRECEIPT','FARE\nRs.','MILEAGE\nORD.','MILEAGE\nOTHER','RAIL\nCONN.','DA\nDAYS','PURPOSE','REMARKS']
def row(vals,height,bold=False):
 global y
 x=8*mm
 for q,ww in zip(vals,widths):
  c.rect(x,y-height,ww*mm,height); c.setFont('ArialUnicode',5.8)
  for i,line in enumerate(q.split('\n')): c.drawCentredString(x+ww*mm/2,y-9-i*7,line)
  x+=ww*mm
 y-=height
row(headers,33,True)
row(['Kolkata','10/10/26','0800','Delhi','10/10/26','1020','AIR','ECONOMY','-','SAMPLE-PNR','8500.00','-','-','YES','1.0','Official tour','-'],35)
row(['Delhi','11/10/26','1800','Kolkata','11/10/26','2020','AIR','ECONOMY','-','SAMPLE-PNR','8500.00','-','-','YES','1.0','Return journey','-'],35)
text(10*mm,y-14,'TOUR LOCATIONS AND OVERNIGHT STAYS',9,True);y-=22;widths=[x*.85 for x in [55,38,38,18,34,34,56,48]];row(['CITY / STATE / CLASS','CHECK-IN','CHECK-OUT','NIGHTS','ACCOMMODATION','CLAIMED Rs.','INVOICE / EVIDENCE','REMARKS'],26,True);row(['Delhi / X_CITY','10-10-2026 11:30','11-10-2026 16:30','1','HOTEL','4000.00','Accommodation bill attached','-'],30);footer(1);c.showPage()
title();text(12*mm,h-55*mm,'CLAIM SUMMARY - PINNED CALCULATION SNAPSHOT v1',11,True);y=h-63*mm;widths=[78,28]
for a,b in [('Railway / Air / Steamer fare','17000.00'),('Incidental / seat-booking charges','-'),('Road mileage','0.00'),('Local tour','0.00'),('Daily allowance - 200% @ ₹750 = ₹1,500',''),('Daily allowance - 150% @ ₹400 = ₹600',''),('Total Daily Allowance','₹2,100'),('Actual expenses / food bill / hotel bill','4000.00'),('Total Claim','23100.00'),('TA Advance deduction','0.00'),('Net Claim','23100.00')]:row([a,b],18,a in ['Total Daily Allowance','Total Claim','Net Claim'])
cy=h-62*mm;text(145*mm,cy,'EMPLOYEE CERTIFICATES / DECLARATIONS',10,True)
cert=['1. I actually travelled by air/rail in the class for which TA has been claimed.','2. I was not provided with corporation conveyance for any claimed road mileage.','3. I was not provided free board or lodging at corporation/government expense.','4. The halts claimed for daily allowance were required for official duty.','5. I was not on leave on any day for which daily allowance is claimed.','6. The journeys were in public-service interest; no Corporation transport was used for claimed mileage.','7. No return-ticket concession was available.','8. I did not take a higher-rate road journey when ordinary public conveyance was available.','9. Original invoices and tickets are enclosed with this HRMS-generated bill.']
for q in cert:cy-=17;text(145*mm,cy,q,6.5)
text(12*mm,45*mm,'Employee signature: ______________________________     Date: __________________',9);text(12*mm,31*mm,'HR Bill receipt / verification: ____________________     Countersigning officer: ____________________',9);text(12*mm,17*mm,'Finance approval placeholder: ____________________',9);footer(2);c.save()
