package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

/** Employee portal: add or update one Journey Event Log entry (Step 1A). */
public record TravelClaimJourneyLegRequest(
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
        Boolean officeArranged,
        String nonReimbursableReason,
        Boolean outOfTourException,
        String outOfTourExceptionReason,
        String purpose,
        String remarks,
        String tourNature,
        String travelCategory,
        String roadVehicleType,
        String tourLocationCityCategory,
        Boolean selfVehicleMileageClaim,
        Long tourLocationId,
        Boolean actualFareClaim
) {
    public TravelClaimJourneyLegRequest(String departureStation, LocalDate departureDate, LocalTime departureTime,
            String arrivalStation, LocalDate arrivalDate, LocalTime arrivalTime, String journeyMode, String travelClass,
            BigDecimal distanceKm, String ticketOrReceiptNumber, BigDecimal fareAmount, BigDecimal ordinaryRoadMileageRate,
            BigDecimal admissibleRoadMileageRate, Boolean railConnected, Boolean officeArranged, String nonReimbursableReason,
            Boolean outOfTourException, String outOfTourExceptionReason, String purpose, String remarks, String tourNature,
            String travelCategory, String roadVehicleType, String tourLocationCityCategory, Boolean selfVehicleMileageClaim, Long tourLocationId) {
        this(departureStation, departureDate, departureTime, arrivalStation, arrivalDate, arrivalTime, journeyMode, travelClass,
                distanceKm, ticketOrReceiptNumber, fareAmount, ordinaryRoadMileageRate, admissibleRoadMileageRate, railConnected,
                officeArranged, nonReimbursableReason, outOfTourException, outOfTourExceptionReason, purpose, remarks, tourNature,
                travelCategory, roadVehicleType, tourLocationCityCategory, selfVehicleMileageClaim, tourLocationId, false);
    }
}
