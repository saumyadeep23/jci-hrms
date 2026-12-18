package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TravelClaimOvernightStay;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record TravelClaimOvernightStayResponse(
        Long id,
        Long claimId,
        int sequenceNo,
        LocalDate stayDate,
        String cityOrLocation,
        String hotelOrGuestHouseName,
        LocalDateTime checkInDateTime,
        LocalDateTime checkOutDateTime,
        Integer numberOfNights,
        String accommodationType,
        String intimationReference,
        boolean outOfTourException,
        String outOfTourExceptionReason,
        String remarks,
        String tourLocationCityCategory,
        BigDecimal claimedAmount,
        Long tourLocationId,
        boolean officeArranged
) {
    public static TravelClaimOvernightStayResponse from(TravelClaimOvernightStay stay) {
        return new TravelClaimOvernightStayResponse(
                stay.getId(), stay.getClaim().getId(), stay.getSequenceNo(),
                stay.getStayDate(), stay.getCityOrLocation(), stay.getHotelOrGuestHouseName(),
                stay.getCheckInDateTime(), stay.getCheckOutDateTime(), stay.getNumberOfNights(),
                stay.getAccommodationType(), stay.getIntimationReference(),
                stay.isOutOfTourException(), stay.getOutOfTourExceptionReason(), stay.getRemarks(),
                stay.getTourLocationCityCategory(), stay.getClaimedAmount(),
                stay.getTourLocation() == null ? null : stay.getTourLocation().getId(), stay.isOfficeProvided());
    }
}
