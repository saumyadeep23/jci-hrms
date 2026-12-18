package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelClaimAccommodationValidationTest {
    private final TravelClaimRepository claims = mock(TravelClaimRepository.class);
    private final TravelClaimOvernightStayRepository stays = mock(TravelClaimOvernightStayRepository.class);
    private final TravelClaimJourneyLegRepository legs = mock(TravelClaimJourneyLegRepository.class);
    private final TravelClaimTourLocationRepository locations = mock(TravelClaimTourLocationRepository.class);
    private final TravelClaimOvernightStayService service = new TravelClaimOvernightStayService(claims, stays, legs,
            mock(TravelClaimActionRepository.class), locations);
    private TravelClaimOvernightStayRequest request(int nights, boolean office, BigDecimal amount) {
        var claim = mock(TravelClaim.class);
        when(claim.getId()).thenReturn(5L); when(claim.getEmployeeCode()).thenReturn("2801");
        when(claim.getStatus()).thenReturn(TravelClaimStatus.DRAFT); when(claim.getEmployee()).thenReturn(mock(Employee.class));
        when(claims.findByIdForUpdate(5L)).thenReturn(Optional.of(claim));
        when(legs.countByClaim_Id(5L)).thenReturn(1L);
        when(locations.findByIdAndClaim_IdAndActiveTrue(7L, 5L)).thenReturn(Optional.of(new TravelClaimTourLocation()));
        return new TravelClaimOvernightStayRequest(LocalDate.of(2026, 11, 26), "Malda", "Hotel",
                LocalDateTime.of(2026, 11, 26, 23, 30), LocalDateTime.of(2026, 11, 27, 10, 0),
                nights, "HOTEL", null, false, null, null, null, amount, 7L, office);
    }
    @Test void officePaidStayIsSavedWithZeroEmployeeClaim() {
        service.addStay(5L, "2801", request(1, true, null));
        verify(stays).save(argThat(s -> s.isOfficeProvided() && s.getClaimedAmount().signum() == 0));
    }
    @Test void rejectsTwoNightsForOneCalendarNight() {
        var req = request(2, false, null);
        assertThatThrownBy(() -> service.addStay(5L, "2801", req)).hasMessageContaining("calendar nights");
        verify(stays, never()).save(any());
    }
    @Test void rejectsPositiveReimbursementOnOfficePaidStay() {
        var req = request(1, true, new BigDecimal("1000"));
        assertThatThrownBy(() -> service.addStay(5L, "2801", req)).hasMessageContaining("Office-arranged");
    }
    @Test void rejectsNegativeClaimedAmount() {
        var req = request(1, false, new BigDecimal("-1"));
        assertThatThrownBy(() -> service.addStay(5L, "2801", req)).hasMessageContaining("negative");
    }
}
