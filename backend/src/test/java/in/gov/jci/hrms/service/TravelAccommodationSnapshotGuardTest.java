package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelAccommodationSnapshotGuardTest {
    private final TravelClaimOvernightStayRepository stays = mock(TravelClaimOvernightStayRepository.class);
    private final TravelClaimCalculationSnapshotRepository snapshots = mock(TravelClaimCalculationSnapshotRepository.class);
    private final TravelClaimDocumentRepository documents = mock(TravelClaimDocumentRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final TravelClaimAboveCeilingService service = new TravelClaimAboveCeilingService(
            mock(TravelClaimRepository.class), mock(TravelClaimJourneyLegRepository.class), stays,
            mock(TravelClaimDaClaimLineRepository.class), snapshots, documents,
            mock(TravelClaimAboveCeilingDeclarationRepository.class), mock(TravelClaimActionRepository.class), mapper);

    @Test void rejectsHistoricalCeilingOnlySnapshot() {
        var snapshot = new TravelClaimCalculationSnapshot(); snapshot.setEmployeeContextSnapshot("{}");
        when(snapshots.findByClaim_IdOrderBySnapshotVersionDesc(5L)).thenReturn(List.of(snapshot));
        assertThatThrownBy(() -> service.requireCurrentAccommodationCalculation(5L)).hasMessageContaining("Recalculate");
    }
    @Test void acceptsMatchingFactsAndRejectsPaymentArrangementChanges() throws Exception {
        var stay = new TravelClaimOvernightStay(); stay.setSequenceNo(1);
        when(stays.findByClaim_IdOrderBySequenceNoAsc(5L)).thenReturn(List.of(stay));
        var snapshot = new TravelClaimCalculationSnapshot();
        snapshot.setEmployeeContextSnapshot(mapper.writeValueAsString(Map.of("accommodationInputFingerprint",
                TravelAccommodationCalculator.fingerprint(List.of(stay), s -> false))));
        when(snapshots.findByClaim_IdOrderBySnapshotVersionDesc(5L)).thenReturn(List.of(snapshot));
        assertThatCode(() -> service.requireCurrentAccommodationCalculation(5L)).doesNotThrowAnyException();
        stay.setOfficeArranged(true);
        assertThatThrownBy(() -> service.requireCurrentAccommodationCalculation(5L)).hasMessageContaining("Recalculate");
    }
}
