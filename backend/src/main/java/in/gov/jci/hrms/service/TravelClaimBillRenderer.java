package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.*;
import in.gov.jci.hrms.dto.Employee360Response;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Service;
import java.awt.Color;
import java.io.*;
import java.math.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/** Portrait, paginating PDF renderer. PIMS supplies particulars; submitted facts and ledgers supply amounts. */
@Service
public class TravelClaimBillRenderer {
    private final Employee360Service pims;
    private final ObjectMapper json;
    static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("dd MMM yyyy");
    static final DateTimeFormatter STAMP=DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm 'IST'").withZone(IST);
    public record Profile(String name,String designation,String scale,BigDecimal basic,String posting) {}
    public TravelClaimBillRenderer(Employee360Service pims,ObjectMapper json){this.pims=pims;this.json=json;}

    public byte[] render(TravelClaim claim,TravelClaimCalculationSnapshot snapshot,List<TravelClaimJourneyLeg> legs,
            List<TravelClaimOvernightStay> stays,Instant generatedAt) {
        Employee360Response employee=pims.getById(claim.getEmployee().getId());
        var places=new LinkedHashSet<String>();
        if(employee.dpcName()!=null && !employee.dpcName().isBlank())places.add(employee.dpcName().trim());
        if(employee.roName()!=null && !employee.roName().isBlank())places.add(employee.roName().trim());
        var profile=new Profile(first(employee.fullName(),claim.getEmployee().getFullName()),
                first(employee.designationTitle(),claim.getEmployee().getDesignation()==null?null:claim.getEmployee().getDesignation().getTitle()),
                first(employee.currentScaleCode(),employee.scaleGrade()),employee.currentBasicPay(),
                places.isEmpty()?"Posting not recorded in PIMS":String.join(", ",places));
        return renderWithProfile(claim,snapshot,legs,stays,generatedAt,profile);
    }

    byte[] renderWithProfile(TravelClaim c,TravelClaimCalculationSnapshot s,List<TravelClaimJourneyLeg> legs,
            List<TravelClaimOvernightStay> stays,Instant when,Profile profile) {
        try(PDDocument document=new PDDocument();ByteArrayOutputStream output=new ByteArrayOutputStream()) {
            var hr=tree(c.getHrAssessment()); var finance=tree(c.getFinanceSanctionDetail());
            if(hr.hasNonNull("snapshotVersion") && hr.path("snapshotVersion").asInt()!=s.getSnapshotVersion()) hr=json.createObjectNode();
            if(finance.hasNonNull("snapshotVersion") && finance.path("snapshotVersion").asInt()!=s.getSnapshotVersion())
                throw new BusinessRuleViolationException("Finance sanction and calculation snapshot do not match");
            boolean sanctioned=c.getStatus()==TravelClaimStatus.FINANCIALLY_APPROVED;
            Map<String,JsonNode> hrRows=index(hr.path("lines"),"key"),financeRows=index(finance.path("lines"),"key");
            Map<String,JsonNode> journeyRows=index(tree(s.getJourneyEligibilityDetail()),"legId");
            Map<String,JsonNode> roadRows=index(tree(s.getRoadLocalTourDetail()).path("road"),"legId");
            Map<String,String> headsByKey=new HashMap<>();
            Map<String,BigDecimal> claimedHeads=new LinkedHashMap<>(),hrHeads=new LinkedHashMap<>(),sanctionHeads=new LinkedHashMap<>();
            List<String[]> journeys=new ArrayList<>();
            for(var leg:legs) {
                String key="LEG:"+leg.getId(); headsByKey.put(key,"ROAD".equals(leg.getJourneyMode())?"Road mileage":"Journey fare");
                var calculation=("ROAD".equals(leg.getJourneyMode())?roadRows:journeyRows).get(String.valueOf(leg.getId()));
                BigDecimal eligible=decimal(calculation,"eligibleAmount");
                BigDecimal amount=decimal(hrRows.get(key),"claimedAmount");
                if(amount==null) amount=leg.isOfficeArranged()?BigDecimal.ZERO:
                        leg.isSelfVehicleMileageClaim() || leg.getFareAmount()==null?eligible:leg.getFareAmount();
                if(amount==null && !leg.isOfficeArranged())throw new BusinessRuleViolationException("Journey amount is unresolved; recalculate the submitted bill");
                add(claimedHeads,headsByKey.get(key),amount);
                String route=value(leg.getDepartureStation())+"\nto "+value(leg.getArrivalStation());
                if(leg.getTicketOrReceiptNumber()!=null && !leg.getTicketOrReceiptNumber().isBlank())route+="\nTicket / receipt: "+leg.getTicketOrReceiptNumber();
                if(leg.getRemarks()!=null && !leg.getRemarks().isBlank())route+="\nRemarks: "+leg.getRemarks();
                if(leg.getPurpose()!=null && !leg.getPurpose().isBlank())route+="\nLeg purpose: "+leg.getPurpose();
                String mode=mode(leg)+(leg.isOfficeArranged()?"\nOffice-arranged":"");
                journeys.add(new String[]{String.valueOf(leg.getSequenceNo()),route,
                        "DEP "+date(leg.getDepartureDate())+" "+time(leg.getDepartureTime())+"\nARR "+date(leg.getArrivalDate())+" "+time(leg.getArrivalTime()),
                        mode,plain(leg.getDistanceKm()),plain(amount)});
            }
            for(var stay:stays) {
                String key="STAY:"+stay.getId();headsByKey.put(key,"Accommodation");
                add(claimedHeads,"Accommodation",stay.isOfficeProvided()?BigDecimal.ZERO:zero(stay.getClaimedAmount()));
            }
            add(claimedHeads,"Daily allowance",s.getDaComponentTotal());add(claimedHeads,"Local tour",s.getLocalTourComponentTotal());
            for(var line:hr.path("lines")) {
                String key=line.path("key").asText(),head=head(line.path("component").asText(),headsByKey.get(key));
                add(hrHeads,head,decimal(line,"recommendedAmount"));
            }
            if(hr.hasNonNull("totals")) {
                claimedHeads.clear();
                for(var line:hr.path("lines"))add(claimedHeads,head(line.path("component").asText(),headsByKey.get(line.path("key").asText())),decimal(line,"claimedAmount"));
            }
            for(var line:finance.path("lines"))add(sanctionHeads,head(line.path("component").asText(),headsByKey.get(line.path("key").asText())),decimal(line,"sanctionedAmount"));
            boolean hasHr=hr.hasNonNull("assessedAt"),hasFinance=finance.hasNonNull("checkedAt");
            BigDecimal claimedTotal=total(claimedHeads),advance=zero(c.getAdvanceReceived());
            BigDecimal hrTotal=hasHr?total(hrHeads):null,financeTotal=hasFinance?total(sanctionHeads):null;
            if(hasFinance && financeTotal.compareTo(zero(decimal(finance,"sanctionedTotal")))!=0)throw new BusinessRuleViolationException("Finance sanction lines do not reconcile");
            if(sanctioned && !hasFinance && c.getFinanceApprovedNetClaim()!=null)financeTotal=c.getFinanceApprovedNetClaim().add(advance);
            Layout page=new Layout(document,c,when);
            page.start("Journey schedule & employee particulars");
            page.paragraph(profile.name(),15,true,Layout.INK,20);
            page.paragraph(value(profile.designation())+" ("+value(profile.scale())+") | Current basic: "+
                    (profile.basic()==null?"Not recorded in PIMS":page.money(profile.basic())),9,false,Layout.INK,15);
            page.label("PURPOSE OF TOUR",c.getPurpose());
            page.table(new String[]{"Tour period","Claim month","Place of posting"},new float[]{160,120,235},List.<String[]>of(new String[]{
                    date(c.getTourStartDate())+" - "+date(c.getTourEndDate()),
                    c.getTourStartDate()==null?"-":c.getTourStartDate().format(DateTimeFormatter.ofPattern("MMMM yyyy")),profile.posting()}),8);
            page.paragraph("Claim bill: "+value(c.getClaimRef())+" | Submitted: "+(c.getSubmittedAt()==null?"-":STAMP.format(c.getSubmittedAt())),8,false,Layout.MUTED,14);
            page.section("01","Journey schedule - all times in IST");
            page.table(new String[]{"No.","Route / reference","Departure / arrival","Mode / class","Distance\nKM","Amount\nclaimed"},
                    new float[]{22,180,110,88,45,70},journeys,7.5f);
            page.section("02","Accommodation & overnight stays");
            if(stays.isEmpty())page.paragraph("No accommodation stay is recorded. Employee accommodation claim: "+page.money(zero(claimedHeads.get("Accommodation"))),8,false,Layout.MUTED,15);
            else {
                List<String[]> hotelRows=new ArrayList<>();
                for(var stay:stays) {
                    String key="STAY:"+stay.getId();
                    hotelRows.add(new String[]{"IN "+datetime(stay.getCheckInDateTime())+"\nOUT "+datetime(stay.getCheckOutDateTime()),
                            value(stay.getHotelOrGuestHouseName())+"\n"+value(stay.getCityOrLocation())+(stay.isOfficeProvided()?"\nOffice-paid - no reimbursement":""),
                            String.valueOf(stay.getNumberOfNights()),plain(stay.isOfficeProvided()?BigDecimal.ZERO:stay.getClaimedAmount()),
                            hasHr?plain(decimal(hrRows.get(key),"recommendedAmount")):"Pending",
                            hasFinance?plain(decimal(financeRows.get(key),"sanctionedAmount")):sanctioned?"Not recorded":"Pending"});
                }
                page.table(new String[]{"Check-in / check-out","Hotel / location","Nights","Claimed","HR verified","Sanctioned"},
                        new float[]{125,155,35,65,65,70},hotelRows,7.5f);
            }
            page.newPage("Claim summary, declarations & Finance sanction");
            page.section("03","Claim & sanctioned summary - calculation v"+s.getSnapshotVersion());
            List<String[]> summary=new ArrayList<>();
            for(String head:List.of("Journey fare","Road mileage","Local tour","Daily allowance","Accommodation"))
                summary.add(new String[]{head,page.money(zero(claimedHeads.get(head))),hasHr?page.money(zero(hrHeads.get(head))):"Pending",hasFinance?page.money(zero(sanctionHeads.get(head))):sanctioned?"Not recorded":"Pending"});
            summary.add(new String[]{"Total",page.money(claimedTotal),hasHr?page.money(hrTotal):"Pending",financeTotal==null?"Pending":page.money(financeTotal)});
            summary.add(new String[]{"Less: TA advance",page.money(advance),hasHr?page.money(advance):"Pending",sanctioned?page.money(advance):"Pending"});
            summary.add(new String[]{"Net claim / recommendation",page.money(claimedTotal.subtract(advance).max(BigDecimal.ZERO)),hasHr?page.money(decimal(hr.path("totals"),"netRecommended")):"Pending",sanctioned?page.money(hasFinance?decimal(finance,"netBeforeDeduction"):c.getFinanceApprovedNetClaim()):"Pending"});
            summary.add(new String[]{"Recoveries / deductions","-","-",sanctioned?page.money(hasFinance?decimal(finance,"deductionAmount"):zero(c.getFinanceDeductionAmount())):"Pending"});
            summary.add(new String[]{"Rounding adjustment","-","-",hasFinance?page.money(decimal(finance,"roundingAdjustment")):sanctioned?"Not recorded":"Pending"});
            summary.add(new String[]{"Net sanctioned / payable","-","-",sanctioned?(hasFinance?page.wholeMoney(decimal(finance,"netPayable")):page.money(c.getFinanceNetPayableAmount())):"Pending sanction"});
            page.table(new String[]{"Claim head","Amount claimed","HR recommended","Finance sanctioned"},new float[]{205,100,105,105},summary,8);
            if(sanctioned && !hasFinance)page.paragraph("Legacy aggregate Finance sanction: head-wise sanction was not recorded for this bill.",8,false,Layout.MUTED,15);
            page.section("04","Daily allowance basis");
            List<String[]> days=new ArrayList<>();
            for(var day:tree(s.getDayWiseDaDetail())) {
                String key="DA:"+day.path("date").asText();var hrLine=hrRows.get(key);
                BigDecimal percent=hrLine==null?decimal(day,"ratePercent"):decimal(hrLine,"daPercent");
                BigDecimal rate=hrLine==null?null:decimal(hrLine,"selectedRate");
                BigDecimal eligible=decimal(day,"eligibleAmount");
                if(rate==null && percent!=null && percent.signum()>0 && eligible!=null)rate=eligible.multiply(new BigDecimal("100")).divide(percent,2,RoundingMode.HALF_UP);
                days.add(new String[]{day.path("date").asText(),plain(percent)+"%"+(rate==null?"":" x "+page.money(rate)),
                        page.money(hrLine==null?eligible:decimal(hrLine,"claimedAmount")),hasHr?page.money(decimal(hrLine,"recommendedAmount")):"Pending",
                        hasFinance?page.money(decimal(financeRows.get(key),"sanctionedAmount")):sanctioned?"Not recorded":"Pending"});
            }
            if(days.isEmpty())page.paragraph("No daily allowance is claimed.",8,false,Layout.MUTED,14);
            else for(String[] day:days)page.paragraph(String.join(" | ",day),7.5f,false,Layout.INK,11);
            page.section("05","Employee certificates & declarations");
            String[] certificates={"I actually travelled by air/rail in the class for which TA has been claimed.",
                    "I was not provided with corporation conveyance for any claimed road mileage.",
                    "I have not claimed reimbursement for office-paid accommodation.",
                    "The halts claimed for daily allowance were required for official duty.",
                    "I was not on leave on any day for which daily allowance is claimed.",
                    "The journeys were in public-service interest; no Government/Corporation transport was used for claimed mileage.",
                    "No return-ticket concession was available.",
                    "I did not take a higher-rate road journey when ordinary public conveyance was available.",
                    "Original invoices and tickets are enclosed with this HRMS-generated bill."};
            for(int i=0;i<certificates.length;i++)page.paragraph((i+1)+". "+certificates[i],7.5f,false,Layout.INK,11);
            page.ensure(165);
            page.section("06","Signatures, verification & sanction");
            page.signatures(profile.name(),c.getFinanceBillStatusByEmployee()==null?null:c.getFinanceBillStatusByEmployee().getFullName());
            if(hasFinance)page.paragraph("Finance declaration: "+finance.path("declaration").asText()+" Confirmed on "+finance.path("checkedAt").asText(),7,false,Layout.MUTED,12);
            if(hasFinance) {
                List<String[]> differences=new ArrayList<>();
                for(var line:finance.path("lines"))if(line.hasNonNull("remarks") && !line.path("remarks").asText().isBlank())
                    differences.add(new String[]{line.path("description").asText(),page.money(decimal(line,"claimedAmount")),page.money(decimal(line,"sanctionedAmount")),line.path("remarks").asText()});
                if(!differences.isEmpty()){page.section("07","Finance sanction remarks");page.table(new String[]{"Line item","Claimed","Sanctioned","Remarks"},new float[]{185,75,75,180},differences,7.5f);}
            }
            page.finish();document.save(output);return output.toByteArray();
        }catch(BusinessRuleViolationException ex){throw ex;}
        catch(Exception ex){throw new IllegalStateException("Could not generate the redesigned TA/DA bill",ex);}
    }

    private JsonNode tree(String value)throws IOException{return value==null?json.createObjectNode():json.readTree(value);}
    private static Map<String,JsonNode> index(JsonNode rows,String field){Map<String,JsonNode> out=new LinkedHashMap<>();for(var row:rows)out.put(row.path(field).asText(),row);return out;}
    private static BigDecimal decimal(JsonNode row,String field){return row!=null && row.hasNonNull(field)?row.path(field).decimalValue():null;}
    private static String head(String component,String journey){return switch(component){case "JOURNEY"->journey==null?"Journey fare":journey;case "ACCOMMODATION"->"Accommodation";case "DA"->"Daily allowance";case "LOCAL_TOUR"->"Local tour";default->component;};}
    private static void add(Map<String,BigDecimal> map,String key,BigDecimal value){map.merge(key,zero(value),BigDecimal::add);}
    private static BigDecimal total(Map<String,BigDecimal> map){return map.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);}
    private static BigDecimal zero(BigDecimal value){return value==null?BigDecimal.ZERO:value;}
    private static String first(String a,String b){return a!=null&&!a.isBlank()?a:b;}
    private static String value(Object value){return value==null?"-":String.valueOf(value);}
    private static String plain(BigDecimal value){return value==null?"-":value.setScale(2,RoundingMode.HALF_UP).toPlainString();}
    private static String date(LocalDate value){return value==null?"-":DAY.format(value);}
    private static String time(LocalTime value){return value==null?"-":value.format(DateTimeFormatter.ofPattern("HH:mm"));}
    private static String datetime(LocalDateTime value){return value==null?"-":value.format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm"));}
    private static String mode(TravelClaimJourneyLeg leg){
        if("ROAD".equals(leg.getJourneyMode()))return "Road\n"+switch(value(leg.getRoadVehicleType())){
            case "AUTO"->"Auto";case "TAXI"->"Taxi";case "CAR"->leg.isSelfVehicleMileageClaim()?"Own car":"Taxi";case "OWN_CAR"->"Own car";
            case "BIKE","OWN_TWO_WHEELER"->leg.isSelfVehicleMileageClaim()?"Own two-wheeler":"Two-wheeler";case "BUS"->"Bus";default->"Road transport";};
        String travelClass=switch(value(leg.getTravelClass())){case "2AC"->"AC II Tier (2AC)";case "3AC"->"AC III Tier (3AC)";case "1AC"->"AC First Class (1AC)";case "CC"->"AC Chair Car (CC)";case "SL"->"Sleeper (SL)";default->value(leg.getTravelClass());};
        return value(leg.getJourneyMode())+"\n"+travelClass;
    }

    /** Coordinates are top-down; every table cell wraps, with continuation pages for large rows. */
    static class Layout {
        static final Color GREEN=new Color(20,83,63),INK=new Color(32,53,46),MUTED=new Color(106,124,112),PALE=new Color(237,244,239),BORDER=new Color(217,229,220);
        static final float LEFT=40,WIDTH=515,BOTTOM=780;
        final PDDocument doc;final TravelClaim claim;final Instant generated;final PDFont regular,bold;final boolean unicode;
        PDPageContentStream cs;float y;String subtitle;
        Layout(PDDocument doc,TravelClaim claim,Instant generated)throws IOException {
            this.doc=doc;this.claim=claim;this.generated=generated;
            Path fonts=Path.of(System.getenv().getOrDefault("WINDIR","C:/Windows"),"Fonts");
            if(Files.isRegularFile(fonts.resolve("arial.ttf")) && Files.isRegularFile(fonts.resolve("arialbd.ttf"))){regular=PDType0Font.load(doc,fonts.resolve("arial.ttf").toFile());bold=PDType0Font.load(doc,fonts.resolve("arialbd.ttf").toFile());unicode=true;}
            else{regular=new PDType1Font(Standard14Fonts.FontName.HELVETICA);bold=new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);unicode=false;}
        }
        String wholeMoney(BigDecimal amount){return amount==null?"Not recorded":(unicode?"₹":"Rs. ")+new java.text.DecimalFormat("#,##0").format(amount);}
        String money(BigDecimal amount){return amount==null?"Not recorded":(unicode?"₹":"Rs. ")+new java.text.DecimalFormat("#,##0.00").format(amount);}
        String clean(String text){String result=value(text).replace('\r',' ').replace('\t',' ');if(!unicode)result=result.replace("₹","Rs. ").replaceAll("[^\\x20-\\x7E\\n]","-");return result;}
        void start(String title)throws IOException{newPage(title);}
        void newPage(String title)throws IOException {
            if(cs!=null)cs.close();subtitle=title;var page=new PDPage(PDRectangle.A4);doc.addPage(page);cs=new PDPageContentStream(doc,page);
            try(var resource=TravelClaimBillRenderer.class.getResourceAsStream("/branding/jci-logo.png")){if(resource!=null){var logo=PDImageXObject.createFromByteArray(doc,resource.readAllBytes(),"JCI");cs.drawImage(logo,LEFT,PDRectangle.A4.getHeight()-58,30,30);}}
            text(LEFT+39,34,"THE JUTE CORPORATION OF INDIA LIMITED",10,true,INK);
            text(LEFT+39,49,"A Government of India Enterprise",7,false,MUTED);
            rect(LEFT,67,WIDTH,1.5f,GREEN);
            text(LEFT,90,"EMPLOYEE CLAIMS / TA & DA",7,true,MUTED);
            text(LEFT,116,"Travelling Allowance Bill",21,true,INK);
            text(LEFT,133,title,8,false,MUTED);
            text(LEFT+WIDTH-22,110,String.format("%02d",doc.getNumberOfPages()),19,true,new Color(170,197,179));y=140;
        }
        void ensure(float height)throws IOException{if(y+height>BOTTOM)newPage(subtitle+" (continued)");}
        void text(float x,float top,String value,float size,boolean strong,Color colour)throws IOException {
            cs.setNonStrokingColor(colour);cs.beginText();cs.setFont(strong?bold:regular,size);cs.newLineAtOffset(x,PDRectangle.A4.getHeight()-top);cs.showText(clean(value).replace('\n',' '));cs.endText();
        }
        void rect(float x,float top,float width,float height,Color colour)throws IOException{cs.setNonStrokingColor(colour);cs.addRect(x,PDRectangle.A4.getHeight()-top-height,width,height);cs.fill();}
        float width(String text,float size,boolean strong)throws IOException{return(strong?bold:regular).getStringWidth(clean(text))*size/1000;}
        List<String> wrap(String text,float available,float size,boolean strong)throws IOException {
            List<String> lines=new ArrayList<>();
            for(String paragraph:clean(text).split("\\n",-1)) {
                String line="";
                for(String word:paragraph.split("\\s+")) {
                    if(word.isEmpty())continue;
                    if(!line.isEmpty() && width(line+" "+word,size,strong)>available){lines.add(line);line="";}
                    while(width(word,size,strong)>available && word.length()>1){int cut=word.length()-1;while(cut>1 && width(word.substring(0,cut),size,strong)>available)cut--;lines.add(word.substring(0,cut));word=word.substring(cut);}
                    line=line.isEmpty()?word:line+" "+word;
                }
                lines.add(line);
            }
            return lines;
        }
        void paragraph(String value,float size,boolean strong,Color colour,float lineHeight)throws IOException{for(String line:wrap(value,WIDTH,size,strong)){ensure(lineHeight);text(LEFT,y+size,line,size,strong,colour);y+=lineHeight;}y+=3;}
        void label(String label,String value)throws IOException{ensure(30);paragraph(label,7,true,MUTED,11);paragraph(value,9,false,INK,13);}
        void section(String number,String title)throws IOException{ensure(55);y+=6;rect(LEFT,y,20,16,GREEN);text(LEFT+4,y+11,number,8,true,Color.WHITE);text(LEFT+27,y+12,title,10,true,INK);y+=22;}
        void table(String[] headers,float[] widths,List<String[]> rows,float size)throws IOException {
            ensure(45);header(headers,widths);
            for(String[] row:rows) {
                List<List<String>> cells=new ArrayList<>();int count=1;
                for(int i=0;i<widths.length;i++){var lines=wrap(i<row.length?row[i]:"",widths[i]-10,size,false);cells.add(lines);count=Math.max(count,lines.size());}
                int start=0;float lineHeight=size+2;
                while(start<count) {
                    int capacity=(int)((BOTTOM-y-8)/lineHeight);
                    if(capacity<1){newPage(subtitle+" (continued)");header(headers,widths);capacity=(int)((BOTTOM-y-8)/lineHeight);}
                    int chunk=Math.min(capacity,count-start);float height=chunk*lineHeight+8,x=LEFT;
                    for(int i=0;i<widths.length;i++) {
                        for(int j=0;j<chunk && start+j<cells.get(i).size();j++)text(x+5,y+size+5+j*lineHeight,cells.get(i).get(start+j),size,false,INK);
                        x+=widths[i];
                    }
                    y+=height;rect(LEFT,y-1,WIDTH,.5f,BORDER);start+=chunk;
                    if(start<count){newPage(subtitle+" (continued)");header(headers,widths);}
                }
            }
            y+=6;
        }
        void header(String[] headers,float[] widths)throws IOException {
            float height=30;rect(LEFT,y,WIDTH,height,PALE);float x=LEFT;
            for(int i=0;i<headers.length;i++){var lines=wrap(headers[i],widths[i]-10,7,true);for(int j=0;j<lines.size();j++)text(x+5,y+11+j*9,lines.get(j),7,true,GREEN);x+=widths[i];}y+=height;
        }
        void signatures(String name,String sanctioner)throws IOException {
            ensure(135);String[] labels={"Employee signature","HR Bill receipt / verification","Countersigning officer","Finance sanction"};
            for(int row=0;row<2;row++){for(int col=0;col<2;col++){float x=LEFT+col*265;rect(x,y+28,245,.6f,BORDER);text(x,y+41,labels[row*2+col],8,true,INK);String detail=row==0&&col==0?name:row==1&&col==1&&sanctioner!=null?sanctioner:"Name, designation & date";int line=0;for(String part:wrap(detail,245,7,false)){text(x,y+51+line*9,part,7,false,MUTED);line++;}}y+=62;}y+=5;
        }
        void finish()throws IOException {
            cs.close();int count=doc.getNumberOfPages();
            for(int i=0;i<count;i++){try(var footer=new PDPageContentStream(doc,doc.getPage(i),PDPageContentStream.AppendMode.APPEND,true,true)){
                cs=footer;rect(LEFT,805,WIDTH,.6f,BORDER);text(LEFT,819,"JCI HRMS | "+value(claim.getClaimRef()),7,false,MUTED);
                text(LEFT,831,"Generated "+STAMP.format(generated),6,false,MUTED);text(LEFT+WIDTH-66,819,"Page "+(i+1)+" of "+count,7,false,MUTED);
            }}cs=null;
        }
    }
}
