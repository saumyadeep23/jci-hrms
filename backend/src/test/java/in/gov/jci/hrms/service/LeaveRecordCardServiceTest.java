package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LeaveRecordCardServiceTest {
    @Mock LeaveTypeRepository typeRepository;
    @Mock LeaveBalanceRepository balanceRepository;
    @Mock LeaveApplicationRepository applicationRepository;
    @Mock LeaveLedgerEntryRepository ledgerRepository;
    @Mock LeaveApplicationActionRepository actionRepository;

    @Test
    void cardCombinesApprovedApplicationAndLateDebitReversalInDateOrder() {
        Employee employee = new Employee("EMP-1", "Asha", "Rao", "asha@example.com", LocalDate.of(2020, 1, 1),
                new Department("D", "Department"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 1L);
        LeaveType cl = new LeaveType("CL", "Casual Leave", BigDecimal.valueOf(8), false, true);
        LeaveType rh = new LeaveType("RH", "Restricted Holiday", BigDecimal.valueOf(2), false, true);
        ReflectionTestUtils.setField(cl, "id", 2L); ReflectionTestUtils.setField(rh, "id", 3L);
        LeaveBalance balance = new LeaveBalance(employee, cl, 2026, BigDecimal.valueOf(8));
        LeaveApplication leave = new LeaveApplication(employee, cl, LocalDate.of(2026, 2, 2),
                LocalDate.of(2026, 2, 2), BigDecimal.ONE, "Personal");
        ReflectionTestUtils.setField(leave, "id", 10L); ReflectionTestUtils.setField(leave, "updatedAt", Instant.parse("2026-02-01T10:00:00Z"));
        leave.setStatus(LeaveApplicationStatus.APPROVED);
        LeaveLedgerEntry debit = new LeaveLedgerEntry(employee, cl, LocalDate.of(2026, 3, 1), new BigDecimal("-0.5"),
                "Late attendance", LeaveLedgerSource.AUTO_LATE_DEDUCTION);
        LeaveLedgerEntry refund = new LeaveLedgerEntry(employee, cl, LocalDate.of(2026, 3, 5), new BigDecimal("0.5"),
                "Regularisation approved", LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND);
        ReflectionTestUtils.setField(debit, "id", 20L); ReflectionTestUtils.setField(refund, "id", 21L);
        when(typeRepository.findByCode("CL")).thenReturn(Optional.of(cl));
        when(typeRepository.findByCode("RH")).thenReturn(Optional.of(rh));
        when(balanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(1L, 2L, 2026)).thenReturn(Optional.of(balance));
        when(applicationRepository.findByEmployeeId(1L)).thenReturn(List.of(leave));
        when(actionRepository.findByApplicationIdOrderByCreatedAtAsc(10L)).thenReturn(List.of());
        when(ledgerRepository.findByEmployeeId(1L)).thenReturn(List.of(debit, refund));

        var cards = new LeaveRecordCardService(typeRepository, balanceRepository, applicationRepository,
                ledgerRepository, actionRepository).get(1L, 2026);
        var clCard = cards.stream().filter(c -> c.leaveTypeCode().equals("CL")).findFirst().orElseThrow();
        assertThat(clCard.openingBalance()).isEqualByComparingTo("8");
        assertThat(clCard.entries()).extracting(e -> e.transactionType())
                .containsExactly("APPROVED_LEAVE", "LATE_ATTENDANCE_DEDUCTION", "REVERSAL");
        assertThat(clCard.closingBalance()).isEqualByComparingTo("7.0");
    }
}
