package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnifiedElReconciliationServiceTest {
    @Test void previewSplitsAt300AndRejects316() {
        LeaveBaselineInitializationRepository baselines=mock(LeaveBaselineInitializationRepository.class);
        LeaveEntitlementBalanceRepository balances=mock(LeaveEntitlementBalanceRepository.class);
        UnifiedElReconciliationEventRepository events=mock(UnifiedElReconciliationEventRepository.class);
        UnifiedElReconciliationService service=new UnifiedElReconciliationService(baselines, balances, mock(LeaveLedgerEntryRepository.class), events);
        Employee employee=mock(Employee.class); when(employee.getId()).thenReturn(2794L); when(employee.getEmployeeCode()).thenReturn("2794");
        LeaveType el=new LeaveType("EL", "EL", BigDecimal.ZERO, true, true); ReflectionTestUtils.setField(el,"id",2L);
        LeaveBaselineInitialization baseline=new LeaveBaselineInitialization(employee,el, LocalDate.of(2026,10,1),new BigDecimal("305")); UUID id=UUID.randomUUID(); ReflectionTestUtils.setField(baseline,"baselineId",id);
        when(baselines.findById(id)).thenReturn(Optional.of(baseline)); when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(2794L,2L,2026)).thenReturn(Optional.empty()); when(events.existsByBaselineId(id)).thenReturn(false);
        assertThat(service.preview(id).mainElCredit()).isEqualByComparingTo("300"); assertThat(service.preview(id).separateElCredit()).isEqualByComparingTo("5");
        LeaveBaselineInitialization tooHigh=new LeaveBaselineInitialization(employee,el, LocalDate.of(2026,10,1),new BigDecimal("316")); UUID high=UUID.randomUUID(); when(baselines.findById(high)).thenReturn(Optional.of(tooHigh));
        assertThatThrownBy(()->service.preview(high)).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("315");
    }
}
