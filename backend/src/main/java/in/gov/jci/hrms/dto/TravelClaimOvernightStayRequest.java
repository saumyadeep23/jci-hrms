package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Employee portal: add or update one Overnight Stay Intimation entry (Step 1B). */
public record TravelClaimOvernightStayRequest(
        LocalDate stayDate,
        String cityOrLocation,
        String hotelOrGuestHouseName,
        LocalDateTime checkInDateTime,
        LocalDateTime checkOutDateTime,
        Integer numberOfNights,
        String accommodationType,
        String intimationReference,
        Boolean outOfTourException,
        String outOfTourExceptionReason,
        String remarks,
        String tourLocationCityCategory,
        BigDecimal claimedAmount,
        Long tourLocationId,
        Boolean officeArranged
) {
    public TravelClaimOvernightStayRequest(LocalDate stayDate, String cityOrLocation, String hotelOrGuestHouseName,
            LocalDateTime checkInDateTime, LocalDateTime checkOutDateTime, Integer numberOfNights,
            String accommodationType, String intimationReference, Boolean outOfTourException,
            String outOfTourExceptionReason, String remarks, String tourLocationCityCategory,
            BigDecimal claimedAmount, Long tourLocationId) {
        this(stayDate, cityOrLocation, hotelOrGuestHouseName, checkInDateTime, checkOutDateTime, numberOfNights,
                accommodationType, intimationReference, outOfTourException, outOfTourExceptionReason, remarks,
                tourLocationCityCategory, claimedAmount, tourLocationId, false);
    }
}
