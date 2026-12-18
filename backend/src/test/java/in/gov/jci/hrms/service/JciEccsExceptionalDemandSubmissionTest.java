package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class JciEccsExceptionalDemandSubmissionTest {
    @Mock JciEccsCollectionBatchRepository batches;
    @Mock JciEccsCollectionDetailRepository details;
    @Mock JciEccsMemberRepository members;
    @Mock EmployeeRepository employees;
    @Mock PayrollBatchRepository payroll;
    @Mock JciEccsLoanRepository loans;
    @Mock JciEccsLoanScheduleRepository schedules;
    @Mock CycleResolverService cycles;
    @Mock JciEccsLifecycleEventService events;
    @Mock JciEccsNovember2026DemandException exception;
    JciEccsCollectionSnapshotService service;
    HrmsPayrollCycle november = new HrmsPayrollCycle("2026-11", LocalDate.of(2026,10,26), LocalDate.of(2026,11,25));
    @BeforeEach void setup() {
        service = new JciEccsCollectionSnapshotService(batches, details, members, employees, payroll, loans, schedules, cycles, events);
        ReflectionTestUtils.setField(service, "november2026Exception", exception);
        when(cycles.resolveForDate(any())).thenReturn(new HrmsPayrollCycle("2026-12", LocalDate.of(2026,11,26), LocalDate.of(2026,12,25)));
    }
    @Test void submitsNovemberAndConsumesExceptionInAudit() {
        when(cycles.resolveForYearMonth(2026,11)).thenReturn(november);
        when(exception.applies(2026,11)).thenReturn(true);
        when(batches.saveAndFlush(any())).thenAnswer(inv -> {
            JciEccsCollectionBatch batch = inv.getArgument(0);
            ReflectionTestUtils.setField(batch, "id", 8L);
            return batch;
        });
        assertThat(service.submitMonthlyDemand(2026,11,9L).alreadySubmitted()).isTrue();
        var order = inOrder(exception, batches, events);
        order.verify(exception).lock(2026,11);
        order.verify(batches).findBySalaryYearAndSalaryMonth(2026,11);
        order.verify(exception).validateUnusedAndUnrun();
        order.verify(batches).saveAndFlush(any());
        verify(events).record(eq("JCIECCS_COLLECTION_BATCH"), eq(8L), eq("NOV2026_EXCEPTION_USED"), isNull(), any(),
                eq(JciEccsNovember2026DemandException.REFERENCE), eq(9L), contains("One-time November 2026"));
    }
    @Test void otherHistoricalCyclesRemainBlocked() {
        when(cycles.resolveForYearMonth(2026,10)).thenReturn(new HrmsPayrollCycle("2026-10", LocalDate.of(2026,9,26),LocalDate.of(2026,10,25)));
        assertThatThrownBy(() -> service.submitMonthlyDemand(2026,10,9L)).hasMessageContaining("current salary cycle 2026-12");
        verify(batches, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }
    @Test void repeatedSubmissionReturnsExistingDemandWithoutConsumingAgain() {
        when(cycles.resolveForYearMonth(2026,11)).thenReturn(november);
        when(exception.applies(2026,11)).thenReturn(true);
        JciEccsCollectionBatch existing = new JciEccsCollectionBatch("DEMAND-2026-11", november,9L,java.math.BigDecimal.ZERO);
        when(batches.findBySalaryYearAndSalaryMonth(2026,11)).thenReturn(Optional.of(existing));
        assertThat(service.submitMonthlyDemand(2026,11,9L).alreadySubmitted()).isTrue();
        verify(exception, never()).validateUnusedAndUnrun();
        verify(batches, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }
}
