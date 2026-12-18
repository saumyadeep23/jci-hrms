package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

public record TravelClaimJourneyLegResponse(
        Long id,
        Long claimId,
        int sequenceNo,
        String departureStation,
        LocalDate departureDate,
        LocalTime departureTime,
        String arrivalStation,
        LocalDate arrivalDate,
        LocalTime arrivalTime,
        String journeyMode,
        String travelClass,
        BigDecimal distanceKm,
        String ticketOrReceiptNumber,
        BigDecimal fareAmount,
        BigDecimal ordinaryRoadMileageRate,
        BigDecimal admissibleRoadMileageRate,
        Boolean railConnected,
        boolean officeArranged,
        String nonReimbursableReason,
        boolean outOfTourException,
        String outOfTourExceptionReason,
        String purpose,
        String remarks,
        String tourNature,
        String travelCategory,
        String roadVehicleType,
        String tourLocationCityCategory,
        boolean selfVehicleMileageClaim,
        Long tourLocationId,
        boolean actualFareClaim
) {
    public static TravelClaimJourneyLegResponse from(TravelClaimJourneyLeg leg) {
        return new TravelClaimJourneyLegResponse(
                leg.getId(), leg.getClaim().getId(), leg.getSequenceNo(),
                leg.getDepartureStation(), leg.getDepartureDate(), leg.getDepartureTime(),
                leg.getArrivalStation(), leg.getArrivalDate(), leg.getArrivalTime(),
                leg.getJourneyMode(), leg.getTravelClass(), leg.getDistanceKm(),
                leg.getTicketOrReceiptNumber(), leg.getFareAmount(),
                leg.getOrdinaryRoadMileageRate(), leg.getAdmissibleRoadMileageRate(),
                leg.getRailConnected(), leg.isOfficeArranged(), leg.getNonReimbursableReason(),
                leg.isOutOfTourException(), leg.getOutOfTourExceptionReason(),
                leg.getPurpose(), leg.getRemarks(),
                leg.getTourNature(), leg.getTravelCategory(), leg.getRoadVehicleType(), leg.getTourLocationCityCategory(),
                leg.isSelfVehicleMileageClaim(),
                leg.getTourLocation() == null ? null : leg.getTourLocation().getId(), leg.isActualFareClaim());
    }
}
