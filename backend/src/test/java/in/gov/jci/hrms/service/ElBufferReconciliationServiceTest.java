package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*; import in.gov.jci.hrms.repository.*; import org.junit.jupiter.api.*; import org.junit.jupiter.api.extension.ExtendWith; import org.mockito.*; import org.mockito.junit.jupiter.MockitoExtension; import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal; import java.time.LocalDate; import java.util.Optional; import static org.assertj.core.api.Assertions.assertThat; import static org.mockito.ArgumentMatchers.any; import static org.mockito.Mockito.*;
@ExtendWith(MockitoExtension.class)
class ElBufferReconciliationServiceTest {
 @Mock LeaveBalanceRepository balances;@Mock LeaveLedgerEntryRepository ledger;@Mock StatutoryLeaveReconciliationRunRepository runs; ElBufferReconciliationService service;LeaveBalance balance;
 @BeforeEach void setup(){service=new ElBufferReconciliationService(balances,ledger,runs);Employee e=mock(Employee.class);LeaveType t=new LeaveType("EL","EL",new BigDecimal("30"),true,true);ReflectionTestUtils.setField(t,"id",2L);balance=new LeaveBalance(e,t,2027,new BigDecimal("290"));balance.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);balance.setBufferDays(new BigDecimal("12"));lenient().when(balances.findForUpdate(1L,2L,2027)).thenReturn(Optional.of(balance));lenient().when(ledger.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));}
 @Test void mergesTo300AndLapsesExcess(){service.reconcile(1L,2L,2027,(short)1,LocalDate.of(2027,6,30));assertThat(balance.getPermanentBalance()).isEqualByComparingTo("300");assertThat(balance.getBufferDays()).isZero();verify(runs).saveAndFlush(any());}
 @Test void rerunIsNoOp(){when(runs.existsByEmployeeIdAndLeaveTypeIdAndCycleYearAndHalfYear(1L,2L,2027,(short)1)).thenReturn(true);service.reconcile(1L,2L,2027,(short)1,LocalDate.of(2027,6,30));verifyNoInteractions(balances,ledger);}
}
