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
    private final TravelClaimBillRenderer renderer;
    public TravelClaimBillService(TravelClaimRepository c, TravelClaimCalculationSnapshotRepository s, TravelClaimJourneyLegRepository l, TravelClaimOvernightStayRepository o, TravelClaimBillArtifactRepository a, TravelClaimBillRenderer renderer){claims=c;snapshots=s;legs=l;stays=o;artifacts=a;this.renderer=renderer;}
    @Transactional
    public byte[] download(Long claimId,String employeeCode,String username){
        TravelClaim claim=claims.findById(claimId).orElseThrow(()->new BusinessRuleViolationException("Travel claim not found"));
        if(!claim.getEmployeeCode().equals(employeeCode)) throw new BusinessRuleViolationException("You can download only your own TA/DA Claim Bill");
        if(claim.getStatus()==TravelClaimStatus.DRAFT||claim.getStatus()==TravelClaimStatus.CANCELLED) throw new BusinessRuleViolationException("TA/DA Claim Bill is available only after submission and before cancellation");
        TravelClaimCalculationSnapshot snapshot=resolveSnapshot(claim);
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
        TravelClaimCalculationSnapshot snapshot=resolveSnapshot(claim);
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
        TravelClaimCalculationSnapshot snapshot=resolveSnapshot(claim);
        if(snapshot.isHasIncompleteInput()||snapshot.isHasPolicyConfigurationGap()||snapshot.isHasNonAdmissibleItem()||snapshot.getGrandTotal()==null) throw new BusinessRuleViolationException("TA/DA Claim Bill cannot be generated: the pinned calculation has unresolved, non-admissible, or configuration-gap results");
        Instant now=Instant.now();
        byte[] pdf=render(claim,snapshot,now);
        TravelClaimBillArtifact audit=new TravelClaimBillArtifact(); audit.setClaim(claim);audit.setCalculationSnapshot(snapshot);audit.setCalculationSnapshotVersion(snapshot.getSnapshotVersion());audit.setGeneratedAt(now);audit.setDownloadedAt(now);audit.setDownloadedByEmployee(claim.getEmployee());audit.setDownloadedByUsername(financeUsername);audit.setPdfContent(pdf);audit.setContentHash(sha256(pdf));artifacts.save(audit);
        return pdf;
    }
    TravelClaimCalculationSnapshot resolveSnapshot(TravelClaim claim) {
        var history=snapshots.findByClaim_IdOrderBySnapshotVersionDesc(claim.getId());
        Integer pinned=null;
        if(claim.getStatus()==TravelClaimStatus.HR_APPROVED || claim.getStatus()==TravelClaimStatus.FINANCIALLY_APPROVED) {
            String ledger=claim.getFinanceSanctionDetail()!=null?claim.getFinanceSanctionDetail():claim.getHrAssessment();
            if(ledger!=null)try {
                var node=new ObjectMapper().readTree(ledger);
                if(node.hasNonNull("snapshotVersion"))pinned=node.path("snapshotVersion").intValue();
            }catch(Exception ex){throw new BusinessRuleViolationException("The bill's pinned assessment could not be read");}
        }
        final Integer version=pinned;
        return history.stream().filter(row->version==null || version.equals(row.getSnapshotVersion())).findFirst()
                .orElseThrow(()->new BusinessRuleViolationException("The bill's pinned calculation snapshot is unavailable"));
    }

    private byte[] render(TravelClaim claim,TravelClaimCalculationSnapshot snapshot,Instant generatedAt) {
        return renderer.render(claim,snapshot,legs.findByClaim_IdOrderBySequenceNoAsc(claim.getId()),
                stays.findByClaim_IdOrderBySequenceNoAsc(claim.getId()),generatedAt);
    }
    /** Concise, snapshot-only DA basis labels; duplicate daily bases intentionally collapse. */
    static List<String> daBreakup(String detail){return daBreakup(detail,null);} static List<String> daBreakup(String detail,BigDecimal expectedTotal){try{JsonNode days=new ObjectMapper().readTree(detail==null?"[]":detail);LinkedHashMap<String,BigDecimal> groups=new LinkedHashMap<>();for(JsonNode day:days){if(!"RESOLVED".equals(day.path("state").asText())||day.path("incompleteInput").asBoolean())return List.of("UNRESOLVED - see policy calculation");String basis=day.path("daBasis").asText();BigDecimal rate=decimal(day,"ratePercent");if("FIXED".equals(basis)){BigDecimal eligible=decimal(day,"eligibleAmount");if(rate==null||eligible==null||rate.signum()==0)return List.of("UNRESOLVED - see policy calculation");String key=rate.stripTrailingZeros().toPlainString()+"% @ "+inr(eligible.multiply(BigDecimal.valueOf(100)).divide(rate,2,java.math.RoundingMode.HALF_UP));groups.merge(key,eligible,BigDecimal::add);}else if("ACTUAL_UP_TO_CEILING".equals(basis)){BigDecimal ceiling=decimal(day,"ceilingAmount");if(rate==null||ceiling==null)return List.of("UNRESOLVED - see policy calculation");groups.putIfAbsent("Actual DA up to "+inr(ceiling)+" ("+rate.stripTrailingZeros().toPlainString()+"%)",BigDecimal.ZERO);}else return List.of("UNRESOLVED - see policy calculation");}BigDecimal sum=groups.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);if(expectedTotal!=null&&sum.compareTo(expectedTotal)!=0)throw new BusinessRuleViolationException("Pinned Daily Allowance detail does not reconcile with the calculation snapshot total");List<String> out=new ArrayList<>();for(var entry:groups.entrySet())out.add(entry.getValue().signum()==0?entry.getKey():entry.getKey()+" = "+inr(entry.getValue()));return out.isEmpty()?List.of("No DA claimed"):out;}catch(BusinessRuleViolationException ex){throw ex;}catch(Exception ex){return List.of("UNRESOLVED - see policy calculation");}}
    private static BigDecimal decimal(JsonNode node,String field){return node.hasNonNull(field)?node.get(field).decimalValue():null;} private static String currency(BigDecimal amount){BigDecimal clean=amount.stripTrailingZeros();return clean.scale()<=0?clean.toPlainString():amount.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString();} private static String inr(BigDecimal amount){return "Rs. "+new DecimalFormat("#,##0.##").format(amount);}
    private static String safe(Object x){return x==null?"-":String.valueOf(x).replaceAll("[^\\x20-\\x7E]","?").replaceAll("[\\r\\n]"," ");} private static String time(Object x){return x==null?"-":x.toString();} private static String plain(BigDecimal x){return x==null?"-":x.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString();} private static String shortDate(LocalDate x){return x==null?"-":DateTimeFormatter.ofPattern("dd/MM/yy").format(x);} private static String money(BigDecimal x){return x==null?"UNRESOLVED":"Rs. "+x.setScale(2,java.math.RoundingMode.HALF_UP);} private static String date(Instant x){return x==null?"-":DATE.withZone(IST).format(x);} private static String trim(String x,int n){return x.length()<=n?x:x.substring(0,n-1)+"...";} private static String sha256(byte[] b){try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception e){throw new IllegalStateException(e);}}
}
