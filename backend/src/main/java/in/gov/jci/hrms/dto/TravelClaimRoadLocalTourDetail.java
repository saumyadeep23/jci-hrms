package in.gov.jci.hrms.dto;

import java.util.List;

/** JSON storage shape for {@code travel_claim_calculation_snapshots.road_local_tour_detail}. */
public record TravelClaimRoadLocalTourDetail(
        List<TravelClaimRoadLegCalculation> road,
        List<TravelClaimLocalTourDayCalculation> localTour
) {}
