package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimFinanceSanction;
import in.gov.jci.hrms.dto.TravelClaimFinanceSanction.*;
import in.gov.jci.hrms.dto.TravelClaimHrAssessment;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import java.math.*;
import java.time.Instant;
import java.util.*;

/** Pure validation: no client totals are trusted, and every changed claim line needs an explanation. */
public final class TravelClaimFinanceSanctionValidator {
    private TravelClaimFinanceSanctionValidator() {}
    public static final String DECLARATION="I have checked the bill, all line items and supporting documents, and found them correct for sanction.";
    public static TravelClaimFinanceSanction validate(TravelClaimHrAssessment hr, List<TravelRoadSettlement.ActualOption> road,
            Request request, Long actor, Instant when) {
        if(request==null || !Boolean.TRUE.equals(request.checkedAndFoundCorrect())) throw error("The checking declaration is mandatory before Finance sanction");
        if(hr==null || hr.assessedAt()==null) throw error("Saved HR line-wise verification is required before Finance sanction");
        if(!Objects.equals(hr.snapshotVersion(),request.snapshotVersion())) throw error("The calculation changed; reload Finance sanction lines");
        if(!Objects.equals(hr.assessedAt(),request.hrAssessedAt())) throw error("HR verification changed; reload and check the bill again");
        if(request.lines()==null || request.lines().size()!=hr.lines().size()) throw error("Every sanction line must be supplied exactly once");
        Map<String,Decision> decisions=new HashMap<>();
        for(var decision:request.lines()) if(decision==null || decision.key()==null || decisions.put(decision.key(),decision)!=null)
            throw error("Duplicate or missing sanction line");
        List<Line> result=new ArrayList<>();
        BigDecimal claimed=BigDecimal.ZERO,total=BigDecimal.ZERO;
        for(var source:hr.lines()) {
            var decision=decisions.remove(source.key()); if(decision==null) throw error("Missing sanction line: "+source.key());
            BigDecimal limit=source.defaultAmount(); boolean actual=Boolean.TRUE.equals(decision.actualFareSanctioned());
            if(actual) {
                var option=road.stream().filter(o -> ("LEG:"+o.legId()).equals(source.key())).findFirst()
                        .orElseThrow(() -> error("Actual-fare sanction is only available for eligible Taxi/Auto lines"));
                if(!option.requested() || !option.billProvided() || option.claimedAmount()==null || option.claimedAmount().signum()<=0)
                    throw error("An employee actual-fare request and linked road bill are required for actual-fare sanction");
                limit=option.claimedAmount();
            }
            BigDecimal amount=decision.amount();
            if(amount==null || amount.signum()<0 || amount.scale()>2 || amount.compareTo(limit)>0)
                throw error("Sanction must be within the claimed/eligible limit: "+source.key());
            if(amount.compareTo(source.claimedAmount())!=0 && (decision.remarks()==null || decision.remarks().isBlank()))
                throw error("Remarks are mandatory when sanction differs from the claim: "+source.key());
            if(actual && (decision.remarks()==null || decision.remarks().isBlank()))
                throw error("Remarks are required for explicit actual-fare sanction");
            if(decision.remarks()!=null && decision.remarks().length()>2000) throw error("Line remarks must not exceed 2000 characters");
            claimed=claimed.add(source.claimedAmount()); total=total.add(amount);
            result.add(new Line(source.key(),source.component(),source.description(),source.claimedAmount(),source.recommendedAmount(),
                    amount,decision.remarks(),actual));
        }
        if(!decisions.isEmpty()) throw error("Sanction contains a line belonging to another bill");
        BigDecimal advance=hr.totals().advance();
        BigDecimal net=total.subtract(advance).max(BigDecimal.ZERO);
        BigDecimal deduction=request.deductionAmount()==null?BigDecimal.ZERO:request.deductionAmount();
        if(deduction.signum()<0 || deduction.scale()>2 || deduction.compareTo(net)>0) throw error("Deductions cannot be negative or exceed the net sanctioned claim");
        if(deduction.signum()>0 && (request.deductionReason()==null || request.deductionReason().isBlank())) throw error("Deduction/recovery comments are mandatory");
        if(request.deductionReason()!=null && request.deductionReason().length()>2000) throw error("Deduction comments must not exceed 2000 characters");
        if(request.remarks()!=null && request.remarks().length()>4000) throw error("Overall remarks must not exceed 4000 characters");
        BigDecimal unrounded=net.subtract(deduction),payable=unrounded.setScale(0,RoundingMode.HALF_UP);
        return new TravelClaimFinanceSanction(hr.snapshotVersion(),List.copyOf(result),claimed,total,advance,net,deduction,
                request.deductionReason(),payable,payable.subtract(unrounded),request.remarks(),actor,when,DECLARATION);
    }
    private static BusinessRuleViolationException error(String message) {return new BusinessRuleViolationException(message);}
}
