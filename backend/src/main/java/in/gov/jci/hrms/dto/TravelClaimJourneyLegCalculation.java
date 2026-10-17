package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** One Journey Event Log leg's resolved journey eligibility (TA2, output #1 per leg). */
public record TravelClaimJourneyLegCalculation(
        Long legId,
        int sequenceNo,
        String journeyMode,
        String travelCategory,
        String state,
        String reason,
        Long policyRowId,
        String fareBasis,
        BigDecimal eligibleAmount
) {}
