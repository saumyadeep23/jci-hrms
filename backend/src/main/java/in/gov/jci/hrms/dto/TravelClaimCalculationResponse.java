package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.util.List;

/**
 * TA2's grouped, read-only calculation result for one claim - either freshly computed
 * ({@code calculateAndSnapshot}) or a previously persisted immutable snapshot ({@code history}).
 * Never carries a sanction or financial-approval action; that is TA4's job.
 */
public record TravelClaimCalculationResponse(
        Long snapshotId,
        Long claimId,
        int snapshotVersion,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        List<TravelClaimJourneyLegCalculation> journeyEligibility,
        List<TravelClaimRoadLegCalculation> roadEligibility,
        List<TravelClaimLocalTourDayCalculation> localTourEligibility,
        List<TravelClaimAccommodationDayCalculation> accommodation,
        List<TravelClaimDayWiseDaCalculation> dayWiseDa,
        TravelClaimComponentTotals totals,
        boolean hasIncompleteInput,
        boolean hasPolicyConfigurationGap,
        boolean hasNonAdmissibleItem,
        boolean hasAmountDeferredToTa3,
        List<String> warningsAndGaps,
        Instant createdAt,
        String createdBy
) {}
