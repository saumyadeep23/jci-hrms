package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.EsbEventLedger;
import in.gov.jci.hrms.repository.EsbEventLedgerRepository;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class EsbEventLedgerServiceTest {
    @Test void sameEffectiveDateUsesFrozenEventRankBeforeOfficeOrderTieBreakers() {
        EsbEventLedgerRepository repository = mock(EsbEventLedgerRepository.class);
        EsbEventLedgerService service = new EsbEventLedgerService(repository);
        EsbEventLedger reinstatement = mock(EsbEventLedger.class);
        EsbEventLedger promotion = mock(EsbEventLedger.class);
        EsbEventLedger transfer = mock(EsbEventLedger.class);
        when(reinstatement.getEventRank()).thenReturn(1);
        when(promotion.getEventRank()).thenReturn(3);
        when(transfer.getEventRank()).thenReturn(6);
        when(repository.findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(9L, "III"))
                .thenReturn(List.of(reinstatement, promotion, transfer));

        assertThat(service.getChronologicalLedger(9L, "III"))
                .extracting(EsbEventLedger::getEventRank).containsExactly(1, 3, 6);
        verify(repository).findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(9L, "III");
    }
}
