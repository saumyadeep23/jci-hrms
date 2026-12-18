package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelClaimClassValidationTest {
    private final TravelClaimRepository claims = mock(TravelClaimRepository.class);
    private final TravelClaimJourneyLegRepository legs = mock(TravelClaimJourneyLegRepository.class);
    private final TravelClassMasterRepository master = mock(TravelClassMasterRepository.class);
    private final TravelClassMasterService catalogue = new TravelClassMasterService(master);
    private final TravelClaimCalculationService calculations = mock(TravelClaimCalculationService.class);
    private final TravelClaimJourneyLegService service = new TravelClaimJourneyLegService(claims, legs,
            mock(TravelClaimActionRepository.class), mock(TravelClaimTourLocationRepository.class), catalogue, calculations);

    private TravelClaimJourneyLegRequest request(String group, String code) {
        TravelClaim claim = mock(TravelClaim.class);
        when(claim.getEmployeeCode()).thenReturn("2801");
        when(claim.getEmployee()).thenReturn(mock(Employee.class));
        when(claim.getStatus()).thenReturn(TravelClaimStatus.DRAFT);
        when(claims.findByIdForUpdate(5L)).thenReturn(Optional.of(claim));
        var req = mock(TravelClaimJourneyLegRequest.class);
        when(req.departureStation()).thenReturn("A"); when(req.arrivalStation()).thenReturn("B");
        when(req.departureDate()).thenReturn(LocalDate.of(2026, 11, 26));
        when(req.arrivalDate()).thenReturn(LocalDate.of(2026, 11, 26));
        when(req.departureTime()).thenReturn(LocalTime.of(10, 0)); when(req.arrivalTime()).thenReturn(LocalTime.of(12, 0));
        when(req.journeyMode()).thenReturn("RAIL");
        when(req.travelCategory()).thenReturn(group); when(req.travelClass()).thenReturn(code);
        when(req.tourLocationId()).thenReturn(null);
        TravelClassMaster row = new TravelClassMaster();
        ReflectionTestUtils.setField(row, "journeyMode", "RAIL");
        ReflectionTestUtils.setField(row, "travelCategory", "SLEEPER");
        ReflectionTestUtils.setField(row, "classCode", "2AC");
        when(master.findByActiveTrueOrderByJourneyModeAscTravelCategoryAscDisplayOrderAsc()).thenReturn(List.of(row));
        return req;
    }

    @Test void savesLegacyCategoryAndClassUsingCanonicalMasterCodes() {
        service.addLeg(5L, "2801", request("CONVENTIONAL", "AC II Tier"));
        verify(legs).save(argThat(leg -> "SLEEPER".equals(leg.getTravelCategory()) && "2AC".equals(leg.getTravelClass())));
        verify(calculations).calculateDraftAndSnapshot(5L, "2801");
    }
    @Test void rejectsClassFromAnotherCategory() {
        var req = request("CHAIR_CAR", "2AC");
        assertThatThrownBy(() -> service.addLeg(5L, "2801", req)).hasMessageContaining("active travel class");
        verify(legs, never()).save(any());
    }
    @Test void rejectsMissingOrInactiveClass() {
        var req = request("SLEEPER", "2AC");
        when(master.findByActiveTrueOrderByJourneyModeAscTravelCategoryAscDisplayOrderAsc()).thenReturn(List.of());
        assertThatThrownBy(() -> service.addLeg(5L, "2801", req)).hasMessageContaining("active travel class");
        verify(legs, never()).save(any());
    }
    @Test void editsRecalculateAfterSavingAndFlushingLatestLeg() {
        var req = request("SLEEPER", "2AC");
        var leg = new TravelClaimJourneyLeg();
        ReflectionTestUtils.setField(leg, "id", 7L);
        leg.setClaim(claims.findByIdForUpdate(5L).orElseThrow());
        leg.setSequenceNo(1); leg.setDepartureDate(req.departureDate());
        when(legs.findByIdAndClaim_Id(7L, 5L)).thenReturn(Optional.of(leg));
        when(legs.findByClaim_IdOrderBySequenceNoAsc(any())).thenReturn(List.of(leg));
        service.updateLeg(5L, 7L, "2801", req);
        var order = inOrder(legs, calculations);
        order.verify(legs).save(leg);
        order.verify(legs).flush();
        order.verify(calculations).calculateDraftAndSnapshot(5L, "2801");
    }

    @Test void removalAndReorderAlsoRefreshCalculation() {
        request("SLEEPER", "2AC");
        var leg = new TravelClaimJourneyLeg(); ReflectionTestUtils.setField(leg, "id", 7L);
        leg.setClaim(claims.findByIdForUpdate(5L).orElseThrow());
        leg.setSequenceNo(1); leg.setDepartureDate(LocalDate.of(2026, 11, 26));
        when(legs.findByIdAndClaim_Id(7L, 5L)).thenReturn(Optional.of(leg));
        when(legs.findByClaim_IdOrderBySequenceNoAsc(any())).thenReturn(List.of(leg));
        service.reorderLegs(5L, "2801", List.of(7L));
        service.removeLeg(5L, 7L, "2801");
        verify(calculations, times(2)).calculateDraftAndSnapshot(5L, "2801");
    }

}
