package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcJourneyLeg;

import java.time.Instant;
import java.time.LocalDate;

/** One resolved journey leg, for both the employee itinerary section and the HR Workbench. */
public record LtcJourneyLegResponse(
        Long id,
        Long applicationId,
        int sequenceNo,
        String fromPlace,
        String toPlace,
        LocalDate journeyDate,
        String journeyMode,
        String travelCategory,
        String resolutionState,
        String resolvedClassCode,
        String resolvedClassLabel,
        String resolvedPolicyCode,
        Integer resolvedPolicyVersion,
        Instant resolvedAt,
        boolean resolvable
) {
    public static LtcJourneyLegResponse from(LtcJourneyLeg leg) {
        return new LtcJourneyLegResponse(
                leg.getId(), leg.getApplication().getId(), leg.getSequenceNo(),
                leg.getFromPlace(), leg.getToPlace(), leg.getJourneyDate(),
                leg.getJourneyMode(), leg.getTravelCategory(),
                leg.getResolutionState(), leg.getResolvedClassCode(), leg.getResolvedClassLabel(),
                leg.getResolvedPolicyCode(), leg.getResolvedPolicyVersion(), leg.getResolvedAt(),
                leg.isResolved());
    }
}
