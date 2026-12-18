package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.dto.*;
import java.time.LocalDateTime;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelClaimTourLocationServiceTest {
    private final TravelClaimRepository claims = mock(TravelClaimRepository.class);
    private final TravelClaimTourLocationRepository locations = mock(TravelClaimTourLocationRepository.class);
    private final StateMasterRepository states = mock(StateMasterRepository.class);
    private final CityCategoryRepository cities = mock(CityCategoryRepository.class);
    private final TravelClaimTourLocationService service = new TravelClaimTourLocationService(
            claims, cities, locations,
            mock(TravelClaimJourneyLegRepository.class), mock(TravelClaimOvernightStayRepository.class), states);
    private final TravelClaim claim = mock(TravelClaim.class);

    @BeforeEach
    void setUp() {
        when(claim.getEmployeeCode()).thenReturn("2801");
    }

    @Test
    void listUsesNonLockingOwnershipLookup() {
        when(claims.findById(4L)).thenReturn(Optional.of(claim));
        when(locations.findByClaim_IdAndActiveTrueOrderBySequenceNoAsc(4L)).thenReturn(List.of());
        assertThat(service.list(4L, "2801")).isEmpty();
        verify(claims, never()).findByIdForUpdate(anyLong());
    }

    @Test
    void listRejectsAnotherEmployeesClaim() {
        when(claims.findById(4L)).thenReturn(Optional.of(claim));
        assertThatThrownBy(() -> service.list(4L, "9999"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("Claim does not belong to employee");
        verifyNoInteractions(locations);
    }

    @Test
    void listRejectsMissingClaim() {
        when(claims.findById(4L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.list(4L, "2801"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("Travel claim not found");
        verifyNoInteractions(locations);
    }

    @Test
    void removeRetainsWriteLockAndOwnershipValidation() {
        when(claims.findByIdForUpdate(4L)).thenReturn(Optional.of(claim));
        assertThatThrownBy(() -> service.remove(4L, 1L, "9999"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("Claim does not belong to employee");
        verify(claims).findByIdForUpdate(4L);
        verify(claims, never()).findById(anyLong());
        verifyNoInteractions(locations);
    }
    private void editableClaim() {
        when(claims.findByIdForUpdate(4L)).thenReturn(Optional.of(claim));
        when(claim.getStatus()).thenReturn(TravelClaimStatus.DRAFT);
    }

    @Test
    void savesOtherDestinationWithoutCreatingMasterCityAndRetainsSequenceAfterRemoval() {
        editableClaim();
        when(states.findByStateCode("WB")).thenReturn(Optional.of(new StateMaster("WB", "West Bengal", StateType.values()[0], true)));
        when(cities.findAll()).thenReturn(List.of());
        TravelClaimTourLocation previous = new TravelClaimTourLocation(); previous.setSequenceNo(3);
        when(locations.findTopByClaim_IdOrderBySequenceNoDesc(4L)).thenReturn(Optional.of(previous));
        when(locations.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var result = service.add(4L, "2801", new TravelClaimTourLocationRequest(null,
                LocalDateTime.of(2026, 11, 26, 13, 0), "WB", " Siliguri ", "OTHERS"));
        assertThat(result.cityId()).isNull();
        assertThat(result.cityName()).isEqualTo("Siliguri");
        assertThat(result.stateCode()).isEqualTo("WB");
        assertThat(result.tadaCityClass()).isEqualTo("OTHERS");
        assertThat(result.sequenceNo()).isEqualTo(4);
        verify(cities, never()).save(any());
    }

    @Test
    void rejectsOtherDestinationClaimingXClass() {
        editableClaim();
        assertThatThrownBy(() -> service.add(4L, "2801", new TravelClaimTourLocationRequest(null,
                LocalDateTime.now(), "WB", "Siliguri", "X_CITY")))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Non-X");
        verifyNoInteractions(locations);
    }

    @Test
    void rejectsInactiveStateAndBlankTown() {
        editableClaim();
        when(states.findByStateCode("WB")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.add(4L, "2801", new TravelClaimTourLocationRequest(null,
                LocalDateTime.now(), "WB", "Siliguri", "OTHERS"))).hasMessageContaining("active state");
        assertThatThrownBy(() -> service.add(4L, "2801", new TravelClaimTourLocationRequest(null,
                LocalDateTime.now(), "WB", "  ", "OTHERS"))).hasMessageContaining("name is required");
        verifyNoInteractions(locations);
    }

    @Test
    void rejectsManualEntryOfConfiguredCity() {
        editableClaim();
        when(states.findByStateCode("WB")).thenReturn(Optional.of(new StateMaster("WB", "West Bengal", StateType.values()[0], true)));
        CityCategory kolkata = mock(CityCategory.class);
        when(kolkata.getStateCode()).thenReturn("WB"); when(kolkata.getCityName()).thenReturn("Kolkata");
        when(cities.findAll()).thenReturn(List.of(kolkata));
        assertThatThrownBy(() -> service.add(4L, "2801", new TravelClaimTourLocationRequest(null,
                LocalDateTime.now(), "WB", " kolkata ", "OTHERS"))).hasMessageContaining("city is configured");
        verifyNoInteractions(locations);
    }

    @Test
    void rejectsChangesToSubmittedClaim() {
        editableClaim(); when(claim.getStatus()).thenReturn(TravelClaimStatus.SUBMITTED);
        assertThatThrownBy(() -> service.add(4L, "2801", new TravelClaimTourLocationRequest(1, LocalDateTime.now())))
                .hasMessageContaining("draft or returned");
        verifyNoInteractions(locations);
    }

}
