package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.CpfApplication;
import in.gov.jci.hrms.entity.CpfFrequencyScope;
import in.gov.jci.hrms.entity.CpfWithdrawalRuleDetail;
import in.gov.jci.hrms.repository.CpfApplicationRepository;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CpfSanctionFrequencyTest {
    @Test
    void applicationBeingSanctionedDoesNotBlockItselfButOtherActiveApplicationsStillCount() {
        var repository = mock(CpfApplicationRepository.class);
        var engine = new CpfWithdrawalRuleEngine(null, null, repository);
        var detail = mock(CpfWithdrawalRuleDetail.class);
        when(detail.getMaxActiveConcurrency()).thenReturn(1);
        when(detail.getFrequencyScope()).thenReturn(CpfFrequencyScope.NONE);
        var pending = mock(CpfApplication.class);
        UUID id = UUID.randomUUID();
        when(pending.getId()).thenReturn(id);
        UUID purpose = UUID.randomUUID();
        when(repository.findByEmployeeCodeAndPurpose_IdAndStatusIn(eq("2811"), eq(purpose), anyList())).thenReturn(List.of(pending));
        assertThat(engine.evaluateFrequency(detail, "2811", purpose, LocalDate.now()).eligible()).isFalse();
        assertThat(engine.evaluateFrequency(detail, "2811", purpose, LocalDate.now(), id).eligible()).isTrue();
        var other = mock(CpfApplication.class);
        when(other.getId()).thenReturn(UUID.randomUUID());
        when(repository.findByEmployeeCodeAndPurpose_IdAndStatusIn(eq("2811"), eq(purpose), anyList())).thenReturn(List.of(pending, other));
        assertThat(engine.evaluateFrequency(detail, "2811", purpose, LocalDate.now(), id).eligible()).isFalse();
    }
}
