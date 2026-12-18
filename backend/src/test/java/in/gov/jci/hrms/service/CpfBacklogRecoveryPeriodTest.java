package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CpfBacklogRecoveryPeriodTest {
    @Test
    void payrollUsesPersistedNovemberCommencementForOctoberBacklogEvenWhenRecordedInDecember() {
        var repository = mock(CpfLoanApplicationRepository.class);
        var policies = mock(CpfLoanRecoveryPolicyService.class);
        var policy = mock(CpfLoanRecoveryPolicy.class);
        when(policies.currentOrThrow()).thenReturn(policy);
        when(policy.getCommencementMode()).thenReturn(CpfLoanRecoveryPolicyService.NEXT_PAYROLL_MONTH_AFTER_DISBURSEMENT);
        var resolver = new CpfLoanPayrollRecoveryResolverService(repository, policies);
        var employee = mock(Employee.class);
        when(employee.getId()).thenReturn(2811L);
        when(employee.getDepartment()).thenReturn(new Department("FIN", "Finance"));
        var loan = new CpfLoanApplication("BACKLOG/1", employee, CpfLoanType.REFUNDABLE_LOAN, "TEMPORARY_HARDSHIP", new BigDecimal("10000"));
        loan.setSanctionDate(LocalDate.of(2026, 10, 15));
        loan.setDisbursedAt(Instant.parse("2026-12-01T12:00:00Z"));
        loan.setRecoveryStartDate(LocalDate.of(2026, 11, 1));
        loan.setStatus(CpfLoanApplicationStatus.DISBURSED);
        loan.setRecoveryPhase(CpfLoanRecoveryPhase.PRINCIPAL);
        loan.setMonthlyRecoveryPrincipal(new BigDecimal("500"));
        loan.setOutstandingBalance(new BigDecimal("10000"));
        when(repository.findByEmployeeIdOrderByCreatedAtDesc(2811L)).thenReturn(List.of(loan));
        assertThat(resolver.resolve(employee, new PayrollBatch("OCT", 10, 2026, "2026-2027")).principal()).isZero();
        assertThat(resolver.resolve(employee, new PayrollBatch("NOV", 11, 2026, "2026-2027")).principal()).isEqualByComparingTo("500");
        assertThat(resolver.resolve(employee, new PayrollBatch("DEC", 12, 2026, "2026-2027")).principal()).isEqualByComparingTo("500");
        assertThat(loan.getRecoveredInstallments()).isZero();
        // Without an explicit backlog date, legacy loans retain next-month-after-disbursement behavior.
        loan.setRecoveryStartDate(null);
        assertThat(resolver.resolve(employee, new PayrollBatch("LEGACY-DEC", 12, 2026, "2026-2027")).principal()).isZero();
        assertThat(resolver.resolve(employee, new PayrollBatch("LEGACY-JAN", 1, 2027, "2026-2027")).principal()).isEqualByComparingTo("500");
    }
}
