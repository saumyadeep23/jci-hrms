package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.text.DecimalFormat;
import java.util.*;

/** TA-3 print/signature bill only; deliberately contains no HR Bill workflow action. */
@Service
public class TravelClaimBillService {
    private static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final TravelClaimRepository claims; private final TravelClaimCalculationSnapshotRepository snapshots;
    private final TravelClaimJourneyLegRepository legs; private final TravelClaimOvernightStayRepository stays;
    private final TravelClaimBillArtifactRepository artifacts;
    public TravelClaimBillService(TravelClaimRepository c, TravelClaimCalculationSnapshotRepository s, TravelClaimJourneyLegRepository l, TravelClaimOvernightStayRepository o, TravelClaimBillArtifactRepository a){claims=c;snapshots=s;legs=l;stays=o;artifacts=a;}
    @Transactional
    public byte[] download(Long claimId,String employeeCode,String username){
        TravelClaim claim=claims.findById(claimId).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));
        if(!claim.getEmployeeCode().equals(employeeCode)) throw new BusinessRuleViolationException("You can download only your own TA/DA Claim Bill");
        if(claim.getStatus()==TravelClaimStatus.DRAFT||claim.getStatus()==TravelClaimStatus.CANCELLED) throw new BusinessRuleViolationException("TA/DA Claim Bill is available only after submission and before cancellation");
        TravelClaimCalculationSnapshot snapshot=snapshots.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst().orElseThrow(()->new BusinessRuleViolationException("No immutable TA/DA calculation snapshot is available for this submitted claim"));
        if(snapshot.isHasIncompleteInput()||snapshot.isHasPolicyConfigurationGap()||snapshot.isHasNonAdmissibleItem()||snapshot.getGrandTotal()==null) throw new BusinessRuleViolationException("TA/DA Claim Bill cannot be generated: the pinned calculation has unresolved, non-admissible, or configuration-gap results");
        Instant now=Instant.now();
        byte[] pdf=render(claim,snapshot,now);
        TravelClaimBillArtifact audit=new TravelClaimBillArtifact(); audit.setClaim(claim);audit.setCalculationSnapshot(snapshot);audit.setCalculationSnapshotVersion(snapshot.getSnapshotVersion());audit.setGeneratedAt(now);audit.setDownloadedAt(now);audit.setDownloadedByEmployee(claim.getEmployee());audit.setDownloadedByUsername(username);audit.setPdfContent(pdf);audit.setContentHash(sha256(pdf));artifacts.save(audit);
        return pdf;
    }
    /** TA4 HR Bill Receipt workspace: same exact generated bill/pinned snapshot as {@link #download}, but for any employee's claim - no ownership check. Never regenerates a new calculation. */
    @Transactional
    public byte[] downloadForHr(Long claimId,String hrUsername){
        TravelClaim claim=claims.findById(claimId).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));
        if(claim.getStatus()==TravelClaimStatus.DRAFT||claim.getStatus()==TravelClaimStatus.CANCELLED) throw new BusinessRuleViolationException("TA/DA Claim Bill is available only after submission and before cancellation");
        TravelClaimCalculationSnapshot snapshot=snapshots.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst().orElseThrow(()->new BusinessRuleViolationException("No immutable TA/DA calculation snapshot is available for this submitted claim"));
        if(snapshot.isHasIncompleteInput()||snapshot.isHasPolicyConfigurationGap()||snapshot.isHasNonAdmissibleItem()||snapshot.getGrandTotal()==null) throw new BusinessRuleViolationException("TA/DA Claim Bill cannot be generated: the pinned calculation has unresolved, non-admissible, or configuration-gap results");
        Instant now=Instant.now();
        byte[] pdf=render(claim,snapshot,now);
        TravelClaimBillArtifact audit=new TravelClaimBillArtifact(); audit.setClaim(claim);audit.setCalculationSnapshot(snapshot);audit.setCalculationSnapshotVersion(snapshot.getSnapshotVersion());audit.setGeneratedAt(now);audit.setDownloadedAt(now);audit.setDownloadedByEmployee(claim.getEmployee());audit.setDownloadedByUsername(hrUsername);audit.setPdfContent(pdf);audit.setContentHash(sha256(pdf));artifacts.save(audit);
        return pdf;
    }
    /** TA5 Finance Bill Examination workspace: same exact generated bill/pinned snapshot as {@link #downloadForHr}, for Finance's own audit trail. Never regenerates a new calculation. */
    @Transactional
    public byte[] downloadForFinance(Long claimId,String financeUsername){
        TravelClaim claim=claims.findById(claimId).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));
        if(claim.getStatus()==TravelClaimStatus.DRAFT||claim.getStatus()==TravelClaimStatus.CANCELLED) throw new BusinessRuleViolationException("TA/DA Claim Bill is available only after submission and before cancellation");
        TravelClaimCalculationSnapshot snapshot=snapshots.findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst().orElseThrow(()->new BusinessRuleViolationException("No immutable TA/DA calculation snapshot is available for this submitted claim"));
        if(snapshot.isHasIncompleteInput()||snapshot.isHasPolicyConfigurationGap()||snapshot.isHasNonAdmissibleItem()||snapshot.getGrandTotal()==null) throw new BusinessRuleViolationException("TA/DA Claim Bill cannot be generated: the pinned calculation has unresolved, non-admissible, or configuration-gap results");
        Instant now=Instant.now();
        byte[] pdf=render(claim,snapshot,now);
        TravelClaimBillArtifact audit=new TravelClaimBillArtifact(); audit.setClaim(claim);audit.setCalculationSnapshot(snapshot);audit.setCalculationSnapshotVersion(snapshot.getSnapshotVersion());audit.setGeneratedAt(now);audit.setDownloadedAt(now);audit.setDownloadedByEmployee(claim.getEmployee());audit.setDownloadedByUsername(financeUsername);audit.setPdfContent(pdf);audit.setContentHash(sha256(pdf));artifacts.save(audit);
        return pdf;
    }
    private byte[] render(TravelClaim c,TravelClaimCalculationSnapshot s,Instant downloadedAt){
      try(PDDocument doc=new PDDocument(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
        Employee e=c.getEmployee(); String designation=e.getDesignation()==null?"Not recorded":safe(e.getDesignation().getTitle());
        PDPage p1=new PDPage(new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()));doc.addPage(p1);try(PDPageContentStream cs=new PDPageContentStream(doc,p1)){
          title(cs,c,e,designation); float y=432; float[] w={78,37,29,78,37,29,48,32,37,70,41,34,34,42,38,66,66};
          String[] h={"DEP\nSTN","DATE","HR","ARR\nSTN","DATE","HR","KIND OF\nJOURNEY","CLASS","DIST\nKM","TICKET /\nRECEIPT","FARE\nRs.","MILEAGE\nORD.","MILEAGE\nOTHER","RAIL\nCONNECTED","DA\nDAYS","PURPOSE","REMARKS"}; y=gridHeader(cs,y,w,h);
          for(TravelClaimJourneyLeg l:legs.findByClaim_IdOrderBySequenceNoAsc(c.getId())){String[] r={safe(l.getDepartureStation()),shortDate(l.getDepartureDate()),time(l.getDepartureTime()),safe(l.getArrivalStation()),shortDate(l.getArrivalDate()),time(l.getArrivalTime()),l.isOfficeArranged()?"Office-arranged / no employee fare claim":safe(l.getJourneyMode()),safe(l.getTravelClass()),plain(l.getDistanceKm()),safe(l.getTicketOrReceiptNumber()),plain(l.getFareAmount()),plain(l.getOrdinaryRoadMileageRate()),plain(l.getAdmissibleRoadMileageRate()),Boolean.TRUE.equals(l.getRailConnected())?"YES":"NO", "-",safe(l.getPurpose()),safe(l.getRemarks())};y=gridRow(cs,y,w,r,42);}
          text(cs,22,y-18,"TOUR LOCATIONS AND OVERNIGHT STAYS",9,true); y-=32; float[] sw={165,105,105,50,75,75,120,101};y=gridHeader(cs,y,sw,new String[]{"CITY / STATE / DERIVED CLASS","CHECK-IN","CHECK-OUT","NIGHTS","ACCOMMODATION","CLAIMED Rs.","INVOICE / EVIDENCE","REMARKS"});for(TravelClaimOvernightStay st:stays.findByClaim_IdOrderBySequenceNoAsc(c.getId()))y=gridRow(cs,y,sw,new String[]{safe(st.getCityOrLocation())+" / "+safe(st.getTourLocationCityCategory()),safe(st.getCheckInDateTime()),safe(st.getCheckOutDateTime()),safe(st.getNumberOfNights()),safe(st.getAccommodationType()),plain(st.getClaimedAmount()),"Attached accommodation bill",safe(st.getRemarks())},34); footer(cs,c,e,designation,downloadedAt,1);
        }
        PDPage p2=new PDPage(new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()));doc.addPage(p2);try(PDPageContentStream cs=new PDPageContentStream(doc,p2)){
          title(cs,c,e,designation);float y=430;text(cs,24,y,"CLAIM SUMMARY - PINNED CALCULATION SNAPSHOT v"+s.getSnapshotVersion(),11,true);y-=20;float[] mw={286,96};List<String[]> summary=new ArrayList<>(List.of(new String[]{"Railway / Air / Steamer fare",plain(s.getJourneyComponentTotal())},new String[]{"Incidental / seat-booking charges","-"},new String[]{"Road mileage",plain(s.getRoadComponentTotal())},new String[]{"Local tour",plain(s.getLocalTourComponentTotal())}));for(String da:daBreakup(s.getDayWiseDaDetail(),s.getDaComponentTotal()))summary.add(new String[]{"Daily allowance - "+da,""});summary.addAll(List.of(new String[]{"Total Daily Allowance",inr(s.getDaComponentTotal())},new String[]{"Actual expenses / food bill / hotel bill",plain(s.getAccommodationComponentTotal())},new String[]{"Total Claim",plain(s.getGrandTotal())},new String[]{"TA Advance deduction",plain(c.getAdvanceReceived())},new String[]{"Net Claim",plain(s.getGrandTotal().subtract(c.getAdvanceReceived()==null?BigDecimal.ZERO:c.getAdvanceReceived()))}));for(String[] r:summary)y=gridRow(cs,y,mw,r,23);float cy=430;text(cs,452,cy,"EMPLOYEE CERTIFICATES / DECLARATIONS",11,true);String[] cert={"1. I actually travelled by air/rail in the class for which TA has been claimed.","2. I was not provided with corporation conveyance for any claimed road mileage.","3. I was not provided free board or lodging at corporation/government expense.","4. The halts claimed for daily allowance were required for official duty.","5. I was not on leave on any day for which daily allowance is claimed.","6. The journeys were in public-service interest; no Government/Corporation transport was used for claimed mileage.","7. No return-ticket concession was available.","8. I did not take a higher-rate road journey when ordinary public conveyance was available.","9. Original invoices and tickets are enclosed with this HRMS-generated bill."};for(String q:cert){cy-=25;text(cs,452,cy,trim(q,56),7,false);}text(cs,24,126,"Employee signature: ______________________________     Date: __________________",9,false);text(cs,24,98,"HR Bill receipt / verification: ____________________     Countersigning officer: ____________________",9,false);text(cs,24,70,"Finance approval placeholder: ____________________",9,false);footer(cs,c,e,designation,downloadedAt,2);
        } doc.save(out);return out.toByteArray();
      }catch(Exception ex){throw new IllegalStateException("Could not generate the TA/DA Claim Bill PDF",ex);}
    }
    private void title(PDPageContentStream cs,TravelClaim c,Employee e,String designation)throws Exception{text(cs,420,558,"THE JUTE CORPORATION OF INDIA LIMITED",14,true);text(cs,420,540,"TRAVELLING ALLOWANCE BILL",13,true);text(cs,25,510,"Headquarters / place of posting: Not recorded in claim snapshot",9,false);text(cs,260,510,"Name: "+safe(e.getFullName()),9,false);text(cs,500,510,"Designation: "+designation,9,false);text(cs,680,510,"Pay: As per employee record",9,false);text(cs,25,494,"Claim Bill No.: "+safe(c.getClaimRef())+"     Submission date: "+date(c.getSubmittedAt())+"     Month: "+(c.getTourStartDate()==null?"-":c.getTourStartDate().getMonth()+" "+c.getTourStartDate().getYear()),9,false);}
    private float gridHeader(PDPageContentStream cs,float y,float[] ws,String[] values)throws Exception{return grid(cs,y,ws,values,34,7,true);} private float gridRow(PDPageContentStream cs,float y,float[] ws,String[] values,float height)throws Exception{return grid(cs,y,ws,values,height,6,false);} private float grid(PDPageContentStream cs,float y,float[] ws,String[] v,float h,float size,boolean bold)throws Exception{float x=(841.89f-sum(ws))/2;for(int i=0;i<ws.length;i++){cs.addRect(x,y-h,ws[i],h);cs.stroke();String[] parts=safe(v[i]).split("\\n");for(int p=0;p<parts.length;p++)text(cs,x+2,y-11-p*(size+1),trim(parts[p],Math.max(4,(int)(ws[i]/(size*.55f)))),size,bold);x+=ws[i];}return y-h;} private float sum(float[] ws){float total=0;for(float width:ws)total+=width;return total;}
    private void text(PDPageContentStream cs,float x,float y,String value,float size,boolean bold)throws Exception{cs.setFont(new PDType1Font(bold?Standard14Fonts.FontName.HELVETICA_BOLD:Standard14Fonts.FontName.HELVETICA),size);cs.beginText();cs.newLineAtOffset(x,y);cs.showText(safe(value));cs.endText();}
    private void footer(PDPageContentStream cs,TravelClaim c,Employee e,String designation,Instant when,int page)throws Exception{String f="TA/DA Claim Bill: "+safe(c.getClaimRef())+"  |  Dated: "+date(c.getSubmittedAt())+"  |  Generated from JCI HRMS  |  Downloaded by "+safe(e.getFullName())+", "+designation+", Place of Posting not recorded  |  On "+DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'").withZone(IST).format(when);text(cs,22,19,f,4.4f,false);text(cs,788,15,"Page "+page,7,false);}
    /** Concise, snapshot-only DA basis labels; duplicate daily bases intentionally collapse. */
    static List<String> daBreakup(String detail){return daBreakup(detail,null);} static List<String> daBreakup(String detail,BigDecimal expectedTotal){try{JsonNode days=new ObjectMapper().readTree(detail==null?"[]":detail);LinkedHashMap<String,BigDecimal> groups=new LinkedHashMap<>();for(JsonNode day:days){if(!"RESOLVED".equals(day.path("state").asText())||day.path("incompleteInput").asBoolean())return List.of("UNRESOLVED - see policy calculation");String basis=day.path("daBasis").asText();BigDecimal rate=decimal(day,"ratePercent");if("FIXED".equals(basis)){BigDecimal eligible=decimal(day,"eligibleAmount");if(rate==null||eligible==null||rate.signum()==0)return List.of("UNRESOLVED - see policy calculation");String key=rate.stripTrailingZeros().toPlainString()+"% @ "+inr(eligible.multiply(BigDecimal.valueOf(100)).divide(rate,2,java.math.RoundingMode.HALF_UP));groups.merge(key,eligible,BigDecimal::add);}else if("ACTUAL_UP_TO_CEILING".equals(basis)){BigDecimal ceiling=decimal(day,"ceilingAmount");if(rate==null||ceiling==null)return List.of("UNRESOLVED - see policy calculation");groups.putIfAbsent("Actual DA up to "+inr(ceiling)+" ("+rate.stripTrailingZeros().toPlainString()+"%)",BigDecimal.ZERO);}else return List.of("UNRESOLVED - see policy calculation");}BigDecimal sum=groups.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);if(expectedTotal!=null&&sum.compareTo(expectedTotal)!=0)throw new BusinessRuleViolationException("Pinned Daily Allowance detail does not reconcile with the calculation snapshot total");List<String> out=new ArrayList<>();for(var entry:groups.entrySet())out.add(entry.getValue().signum()==0?entry.getKey():entry.getKey()+" = "+inr(entry.getValue()));return out.isEmpty()?List.of("No DA claimed"):out;}catch(BusinessRuleViolationException ex){throw ex;}catch(Exception ex){return List.of("UNRESOLVED - see policy calculation");}}
    private static BigDecimal decimal(JsonNode node,String field){return node.hasNonNull(field)?node.get(field).decimalValue():null;} private static String currency(BigDecimal amount){BigDecimal clean=amount.stripTrailingZeros();return clean.scale()<=0?clean.toPlainString():amount.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString();} private static String inr(BigDecimal amount){return "Rs. "+new DecimalFormat("#,##0.##").format(amount);}
    private static String safe(Object x){return x==null?"-":String.valueOf(x).replaceAll("[^\\x20-\\x7E]","?").replaceAll("[\\r\\n]"," ");} private static String time(Object x){return x==null?"-":x.toString();} private static String plain(BigDecimal x){return x==null?"-":x.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString();} private static String shortDate(LocalDate x){return x==null?"-":DateTimeFormatter.ofPattern("dd/MM/yy").format(x);} private static String money(BigDecimal x){return x==null?"UNRESOLVED":"Rs. "+x.setScale(2,java.math.RoundingMode.HALF_UP);} private static String date(Instant x){return x==null?"-":DATE.withZone(IST).format(x);} private static String trim(String x,int n){return x.length()<=n?x:x.substring(0,n-1)+"...";} private static String sha256(byte[] b){try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception e){throw new IllegalStateException(e);}}
}
