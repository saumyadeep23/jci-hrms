package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimHrAssessment;
import in.gov.jci.hrms.dto.TravelClaimHrAssessment.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.Instant;
import java.util.*;
import static java.math.BigDecimal.ZERO;

/** Line-wise HR recommendation. Never changes claim facts, policy calculations or Finance sanction. */
@Service
public class TravelClaimHrAssessmentService {
    private final TravelClaimRepository claims;
    private final TravelClaimCalculationSnapshotRepository snapshots;
    private final TravelClaimJourneyLegRepository legs;
    private final TravelClaimOvernightStayRepository stays;
    private final TravelClaimDocumentRepository documents;
    private final TravelClaimDaClaimLineRepository daClaims;
    private final TadaOutstationEntitlementRepository rates;
    private final TravelClaimActionRepository actions;
    private final EmployeeRepository employees;
    private final ObjectMapper json;

    public TravelClaimHrAssessmentService(TravelClaimRepository claims, TravelClaimCalculationSnapshotRepository snapshots,
            TravelClaimJourneyLegRepository legs, TravelClaimOvernightStayRepository stays,
            TravelClaimDocumentRepository documents, TravelClaimDaClaimLineRepository daClaims,
            TadaOutstationEntitlementRepository rates, TravelClaimActionRepository actions,
            EmployeeRepository employees, ObjectMapper json) {
        this.claims=claims; this.snapshots=snapshots; this.legs=legs; this.stays=stays;
        this.documents=documents; this.daClaims=daClaims; this.rates=rates; this.actions=actions;
        this.employees=employees; this.json=json;
    }

    @Transactional(readOnly=true)
    public TravelClaimHrAssessment get(Long id) {
        TravelClaim claim=claims.findById(id).orElseThrow(() -> error("Travel claim not found"));
        requireVisible(claim);
        if (claim.getHrAssessment()!=null && claim.getStatus()!=TravelClaimStatus.SUBMITTED
                && claim.getFinanceBillStatus()!=TravelClaimFinanceBillStatus.RETURNED_TO_HR) return decode(claim.getHrAssessment());
        var defaults=defaults(claim);
        if (claim.getHrAssessment()==null) return defaults;
        var saved=decode(claim.getHrAssessment());
        return Objects.equals(saved.inputFingerprint(), defaults.inputFingerprint()) ? saved : defaults;
    }

    @Transactional
    public TravelClaimHrAssessment save(Long id, Long actorId, Request request) {
        TravelClaim claim=claims.findByIdForUpdate(id).orElseThrow(() -> error("Travel claim not found"));
        boolean returned=claim.getStatus()==TravelClaimStatus.HR_APPROVED
                && claim.getFinanceBillStatus()==TravelClaimFinanceBillStatus.RETURNED_TO_HR;
        if (claim.getStatus()!=TravelClaimStatus.SUBMITTED && !returned) throw error("HR verification is locked after forwarding to Finance");
        if (claim.getPhysicalBillStatus()!=TravelClaimPhysicalBillStatus.RECEIVED) throw error("Record receipt of the physical bill before verifying amounts");
        var fresh=defaults(claim);
        if (request==null || !Objects.equals(request.snapshotVersion(),fresh.snapshotVersion()))
            throw error("Calculation changed; reload the HR assessment");
        Employee actor=employees.findById(actorId).orElseThrow(() -> error("HR employee not found"));
        var verified=validate(fresh,request,actorId,Instant.now());
        claim.setHrAssessment(encode(verified));
        claims.save(claim);
        var action=new TravelClaimAction(); action.setClaim(claim); action.setActionType(TravelClaimActionType.HR_VERIFY);
        action.setActorEmployeeId(actorId); action.setActorEmployeeCode(actor.getEmployeeCode());
        action.setFromStatus(claim.getStatus()); action.setToStatus(claim.getStatus());
        action.setActionReason("HR amount verification saved"+(request.remarks()==null?"":": "+request.remarks()));
        action.setSupplementaryData(encode(verified)); actions.save(action);
        return verified;
    }

    @Transactional(readOnly=true)
    public void requireCurrent(TravelClaim claim) {
        if (claim.getHrAssessment()==null) throw error("Complete and save the line-wise HR amount verification before forwarding to Finance");
        var saved=decode(claim.getHrAssessment()); var fresh=defaults(claim);
        if (!Objects.equals(saved.inputFingerprint(),fresh.inputFingerprint()))
            throw error("HR amount verification is stale; review the latest calculation and save it again");
        // Recheck every stored decision against current facts, evidence and policy limits.
        validate(fresh,new Request(saved.snapshotVersion(),saved.lines().stream().map(l ->
                new Decision(l.key(),l.recommendedAmount(),l.remarks(),l.daPercent(),l.ratePolicyRowId())).toList(),saved.remarks()),
                saved.assessedBy(),saved.assessedAt());
    }

    public static TravelClaimHrAssessment validate(TravelClaimHrAssessment defaults, Request request, Long actor, Instant when) {
        if (request.lines()==null || request.lines().size()!=defaults.lines().size()) throw error("Every assessment line must be supplied exactly once");
        Map<String,Decision> decisions=new HashMap<>();
        for (Decision d:request.lines()) if(d==null || d.key()==null || decisions.put(d.key(),d)!=null) throw error("Duplicate or missing assessment line");
        List<Line> result=new ArrayList<>();
        for(Line line:defaults.lines()) {
            var d=decisions.remove(line.key()); if(d==null) throw error("Missing assessment line: "+line.key());
            BigDecimal amount=d.amount(), selectedRate=null;
            if("DA".equals(line.component())) {
                if(d.daPercent()==null || d.daPercent().signum()<0 || d.daPercent().scale()>2
                        || d.daPercent().compareTo(line.maxDaPercent())>0) throw error("DA percentage exceeds the eligible duration percentage");
                var rate=line.rateOptions().stream().filter(r -> Objects.equals(r.policyRowId(),d.ratePolicyRowId())).findFirst()
                        .orElseThrow(() -> error("Select an eligible DA rate from the dropdown"));
                selectedRate=rate.amount();
                amount=selectedRate.multiply(d.daPercent()).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);
            }
            if(amount==null || amount.signum()<0 || amount.scale()>2 || amount.compareTo(line.defaultAmount())>0)
                throw error("Verified amount must be between zero and the lower of claimed amount and eligibility: "+line.key());
            if(amount.compareTo(line.defaultAmount())<0 && (d.remarks()==null || d.remarks().isBlank()))
                throw error("Remarks are required for every reduction: "+line.key());
            if(d.remarks()!=null && d.remarks().length()>2000) throw error("Line remarks must not exceed 2000 characters");
            result.add(new Line(line.key(),line.component(),line.itemId(),line.date(),line.description(),line.claimedAmount(),
                    line.ceilingAmount(),line.defaultAmount(),amount,d.remarks(),d.daPercent(),line.maxDaPercent(),
                    line.rateOptions(),d.ratePolicyRowId(),selectedRate));
        }
        if(!decisions.isEmpty()) throw error("Assessment contains a line belonging to another claim");
        if(request.remarks()!=null && request.remarks().length()>4000) throw error("Assessment remarks must not exceed 4000 characters");
        return new TravelClaimHrAssessment(defaults.snapshotVersion(),List.copyOf(result),totals(result,defaults.totals().advance()),
                request.remarks(),actor,when,defaults.inputFingerprint());
    }

    private TravelClaimHrAssessment defaults(TravelClaim c) {
        var s=snapshots.findByClaim_IdOrderBySnapshotVersionDesc(c.getId()).stream().findFirst()
                .orElseThrow(() -> error("Calculate the bill before HR amount verification"));
        if(s.isHasIncompleteInput() || s.isHasPolicyConfigurationGap() || s.isHasNonAdmissibleItem())
            throw error("Resolve calculation gaps before HR amount verification");
        List<Line> result=new ArrayList<>();
        var journey=tree(s.getJourneyEligibilityDetail()); var road=tree(s.getRoadLocalTourDetail());
        var accommodation=tree(s.getAccommodationDetail()); var da=tree(s.getDayWiseDaDetail());
        for(var leg:legs.findByClaim_IdOrderBySequenceNoAsc(c.getId())) {
            var row=find("ROAD".equals(leg.getJourneyMode())?road.path("road"):journey,"legId",leg.getId());
            BigDecimal eligible=leg.isOfficeArranged()?ZERO:decimal(row,"eligibleAmount");
            if(eligible==null) throw error("Journey leg "+leg.getSequenceNo()+" has no resolved amount; recalculate the bill");
            BigDecimal claimed=leg.isOfficeArranged()?ZERO:leg.getFareAmount();
            if(claimed==null || leg.isSelfVehicleMileageClaim()) claimed=eligible;
            result.add(line("LEG:"+leg.getId(),"JOURNEY",leg.getId(),String.valueOf(leg.getDepartureDate()),
                    "Leg "+leg.getSequenceNo()+": "+leg.getDepartureStation()+" to "+leg.getArrivalStation()+" ("+leg.getJourneyMode()+")",claimed,eligible));
        }
        for(var stay:stays.findByClaim_IdOrderBySequenceNoAsc(c.getId())) {
            BigDecimal eligible=ZERO; boolean found=false;
            for(var row:accommodation) if(row.path("stayId").asLong(-1)==stay.getId()) {
                found=true; var value=decimal(row,"eligibleAmount"); if(value==null) throw error("Accommodation eligibility is unresolved");
                eligible=eligible.add(value);
            }
            if(!found && !stay.isOfficeProvided()) throw error("Recalculate the accommodation nights before HR verification");
            if(stay.isOfficeProvided() || !documents.existsByClaim_IdAndCategoryAndStay_Id(c.getId(),"ACCOMMODATION_BILL",stay.getId())) eligible=ZERO;
            result.add(line("STAY:"+stay.getId(),"ACCOMMODATION",stay.getId(),String.valueOf(stay.getStayDate()),
                    "Stay "+stay.getSequenceNo()+": "+stay.getHotelOrGuestHouseName()+(stay.isOfficeProvided()?" (Office-paid)":""),
                    stay.isOfficeProvided()?ZERO:zero(stay.getClaimedAmount()),eligible));
        }
        var claimedDa=daClaims.findByClaim_IdOrderByTourDateAsc(c.getId());
        var policyRates=s.getPolicyId()==null ? rates.findAll() : rates.findByPolicy_Id(s.getPolicyId());
        for(var row:da) {
            String date=row.path("date").asText(); BigDecimal percent=decimal(row,"ratePercent");
            if(percent==null || !"RESOLVED".equals(row.path("state").asText())) throw error("DA calculation is unresolved for "+date);
            String city=row.path("cityCategory").asText();
            List<Rate> choices=policyRates.stream().filter(r -> r.isActive() && r.getGradeScale()!=null
                    && matchesSnapshotRate(r,s,java.time.LocalDate.parse(date))
                    && r.getDaAmount()!=null && r.getDaAmount().signum()>=0)
                    .sorted(Comparator.comparing(TadaOutstationEntitlement::getId))
                    .map(r -> new Rate(r.getId(),r.getCityCategory()+" / "+r.getGradeScale().getScaleCode()+" / "+r.getDaAmount(),r.getDaAmount())).toList();
            var matching=choices.stream().filter(r -> r.label().startsWith(city+" / ")).toList();
            if(matching.isEmpty()) throw error("No eligible DA rate is configured for "+city+" on "+date);
            if(choices.stream().collect(java.util.stream.Collectors.groupingBy(r -> r.label().split(" / ")[0],java.util.stream.Collectors.counting())).values().stream().anyMatch(n -> n>1))
                throw error("Ambiguous eligible DA policy rates; correct the policy configuration");
            var rate=matching.getFirst();
            BigDecimal limit=rate.amount().multiply(percent).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);
            BigDecimal claimed=claimedDa.stream().filter(d -> date.equals(d.getTourDate().toString()))
                    .map(TravelClaimDaClaimLine::getClaimedAmount).findFirst().orElse(decimal(row,"eligibleAmount"));
            if(claimed==null) throw error("Record the employee's DA claim for "+date);
            BigDecimal max=claimed.min(limit);
            // A lower claimed DA amount is represented by a lower percentage rather than a manual amount field.
            BigDecimal initialPercent=rate.amount().signum()==0?ZERO:max.multiply(new BigDecimal("100")).divide(rate.amount(),2,RoundingMode.DOWN);
            BigDecimal amount=rate.amount().multiply(initialPercent).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);
            result.add(new Line("DA:"+date,"DA",null,date,"Daily allowance / "+city,claimed,limit,amount,amount,null,
                    initialPercent,percent,choices,rate.policyRowId(),rate.amount()));
        }
        for(var row:road.path("localTour")) {
            var amount=decimal(row,"eligibleAmount"); if(amount==null) throw error("Local tour calculation is unresolved");
            String date=row.path("date").asText(); result.add(line("LOCAL:"+date,"LOCAL_TOUR",null,date,"Local tour allowance",amount,amount));
        }
        var totals=totals(result,zero(c.getAdvanceReceived()));
        String evidence=encode(result)+"|"+s.getId()+"|"+s.getSnapshotVersion()+"|"+totals.advance();
        try {
            String digest=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(evidence.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            return new TravelClaimHrAssessment(s.getSnapshotVersion(),List.copyOf(result),totals,null,null,null,digest);
        } catch(java.security.NoSuchAlgorithmException ex) {throw new IllegalStateException(ex);}
    }

    static boolean matchesSnapshotRate(TadaOutstationEntitlement rate, TravelClaimCalculationSnapshot snapshot, java.time.LocalDate date) {
        var policy=rate.getPolicy();
        if(policy==null || !"ACTIVE".equals(policy.getStatus()) || !("BOTH".equals(policy.getScope()) || "TOUR".equals(policy.getScope()))
                || policy.getEffectiveFrom()==null || date.isBefore(policy.getEffectiveFrom())
                || policy.getEffectiveTo()!=null && date.isAfter(policy.getEffectiveTo())) return false;
        if(snapshot.getPolicyId()!=null && !Objects.equals(snapshot.getPolicyId(),policy.getId())) return false;
        if(snapshot.getGradeScaleId()!=null) return Objects.equals(snapshot.getGradeScaleId(),rate.getGradeScale().getId());
        // Legacy snapshots omitted IDs but did retain the pay scale used by the calculation.
        try {
            String scale=new ObjectMapper().readTree(snapshot.getEmployeeContextSnapshot()).path("gradeScaleCode").asText();
            return !scale.isBlank() && scale.equals(rate.getGradeScale().getScaleCode());
        } catch(Exception ex) { return false; }
    }
    private static Line line(String key,String component,Long id,String date,String description,BigDecimal claim,BigDecimal ceiling) {
        if(claim.signum()<0 || ceiling.signum()<0) throw error("Claim/eligibility cannot be negative");
        var amount=claim.min(ceiling).setScale(2,RoundingMode.HALF_UP);
        return new Line(key,component,id,date,description,claim,ceiling,amount,amount,null,null,null,List.of(),null,null);
    }
    private static Totals totals(List<Line> rows, BigDecimal advance) {
        BigDecimal claimed=rows.stream().map(Line::claimedAmount).reduce(ZERO,BigDecimal::add);
        BigDecimal recommended=rows.stream().map(Line::recommendedAmount).reduce(ZERO,BigDecimal::add);
        return new Totals(claimed,recommended,advance,recommended.subtract(advance).max(ZERO));
    }
    private void requireVisible(TravelClaim c) {
        if(!Set.of(TravelClaimStatus.SUBMITTED,TravelClaimStatus.HR_APPROVED,TravelClaimStatus.FINANCIALLY_APPROVED).contains(c.getStatus()))
            throw error("Bill is not available for HR verification");
    }
    public TravelClaimHrAssessment decode(String value) { try{return json.readValue(value,TravelClaimHrAssessment.class);}catch(Exception ex){throw error("Stored HR verification could not be read");} }
    private String encode(Object value) { try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException("Cannot serialize HR verification",ex);} }
    private JsonNode tree(String value) { try{return json.readTree(value==null?"[]":value);}catch(Exception ex){throw error("Calculation details could not be read");} }
    private JsonNode find(JsonNode rows,String field,Long id) {for(var row:rows) if(row.path(field).asLong(-1)==id) return row; return json.createObjectNode();}
    private static BigDecimal decimal(JsonNode row,String field) {return row.hasNonNull(field)?row.path(field).decimalValue():null;}
    private static BigDecimal zero(BigDecimal value) {return value==null?ZERO:value;}
    private static BusinessRuleViolationException error(String text) {return new BusinessRuleViolationException(text);}
}
