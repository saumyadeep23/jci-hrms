package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** One Journey Event Log ROAD leg's resolved road entitlement (TA2, output #2 per leg). */
public record TravelClaimRoadLegCalculation(
        Long legId,
        int sequenceNo,
        String roadVehicleType,
        String state,
        String reason,
        Long policyRowId,
        String fareBasis,
        BigDecimal eligibleAmount
) {}
