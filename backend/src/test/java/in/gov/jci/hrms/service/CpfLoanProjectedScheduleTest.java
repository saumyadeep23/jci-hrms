package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CpfLoanApplicationRequest;
import in.gov.jci.hrms.dto.CpfLoanApplicationResponse;
import in.gov.jci.hrms.dto.CpfLoanProjectedScheduleResponse;
import in.gov.jci.hrms.dto.CpfLoanSanctionRequest;
import in.gov.jci.hrms.entity.CpfLedgerEntryType;
import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.CpfLoanType;
import in.gov.jci.hrms.entity.CpfStatutoryInterestRate;
import in.gov.jci.hrms.entity.CpfTrustMemberLedgerEntry;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import in.gov.jci.hrms.repository.CpfStatutoryInterestRateRepository;
import in.gov.jci.hrms.repository.CpfTrustMemberLedgerEntryRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Section 5 (merged Loans & Advances dashboard verification): the CPF repayment-schedule projection -
 * CpfLoanApplicationService.projectRemainingSchedule - proving it reuses the loan's own live state and
 * the exact min(standardInstallment, outstanding) rule CpfLedgerSyncService applies for real, rather than
 * a generic reducing-balance recomputation (principal and interest never both recover in the same
 * projected row, matching this scheme's own two-phase design).
 */
@SpringBootTest
@Transactional
class CpfLoanProjectedScheduleTest {

    @Autowired private CpfLoanApplicationService cpfLoanApplicationService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private CpfTrustMemberLedgerEntryRepository ledgerRepository;
    @Autowired private CpfStatutoryInterestRateRepository rateRepository;
    @Autowired private CpfLoanApplicationRepository loanRepository;

    private static final LocalDate SANCTION_DATE = LocalDate.of(2051, 6, 15);
    private Employee employee;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("CPFPROJ", "CPF Projected Schedule Test Dept"));
        Designation designation = designationRepository.save(new Designation("CPF Projected Schedule Test Officer"));
        employee = employeeRepository.save(new Employee("EMP-CPFPROJ-1", "Schedule", "Tester",
                "cpfproj1@example.com", LocalDate.of(1986, 9, 1), department, designation));
        rateRepository.save(new CpfStatutoryInterestRate("2051-2052", new BigDecimal("8.25"), new BigDecimal("1.00"),
                "EPFO/RATIF/2051-52/01", LocalDate.of(2051, 4, 1)));
        ledgerRepository.save(new CpfTrustMemberLedgerEntry(employee, "2050-2051", LocalDate.of(2051, 1, 31),
                CpfLedgerEntryType.OPENING_BALANCE, new BigDecimal("50000.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("50000.00")));
    }

    private CpfLoanApplication disbursedLoan(int totalInstallments, int interestInstallments) {
        CpfLoanApplicationResponse applied = cpfLoanApplicationService.applyLoan(
                new CpfLoanApplicationRequest(employee.getId(), CpfLoanType.REFUNDABLE_LOAN, "HOUSING",
                        new BigDecimal("5000.00"), totalInstallments, "Projected schedule test"), null);
        cpfLoanApplicationService.sanctionLoan(applied.id(),
                new CpfLoanSanctionRequest(new BigDecimal("5000.00"), "SANC/PROJ/" + applied.id(), SANCTION_DATE,
                        totalInstallments, interestInstallments, null, null, null), null);
        cpfLoanApplicationService.disburseLoan(applied.id(), null);
        return loanRepository.findById(applied.id()).orElseThrow();
    }

    @Test
    void freshlyDisbursedLoan_projectsExactPrincipalInstallments_thenInterestInstallments() {
        CpfLoanApplication loan = disbursedLoan(2, 1);

        CpfLoanProjectedScheduleResponse projection = cpfLoanApplicationService.projectRemainingSchedule(loan.getId());

        assertThat(projection.available()).isTrue();
        assertThat(projection.assumptionNote()).isNotBlank();

        var principalRows = projection.installments().stream().filter(r -> r.phase().equals("PRINCIPAL")).toList();
        assertThat(principalRows).hasSize(2);
        assertThat(principalRows.get(0).installmentNo()).isEqualTo(1);
        assertThat(principalRows.get(0).amount()).isEqualByComparingTo("2500.00");
        assertThat(principalRows.get(1).installmentNo()).isEqualTo(2);
        assertThat(principalRows.get(1).amount()).isEqualByComparingTo("2500.00");
        // Final principal installment always exactly zeroes the balance - never a residual from rounding.
        assertThat(principalRows.get(1).balanceAfter()).isEqualByComparingTo("0.00");

        var interestRows = projection.installments().stream().filter(r -> r.phase().equals("INTEREST")).toList();
        assertThat(interestRows).hasSize(1);
        assertThat(interestRows.get(0).installmentNo()).isEqualTo(1);
        assertThat(interestRows.get(0).balanceAfter()).isEqualByComparingTo("0.00");
        // Every interest row's amount is capped at the loan's own standard interest installment - never
        // invented, never exceeding what the loan itself records.
        assertThat(interestRows.get(0).amount()).isLessThanOrEqualTo(loan.getMonthlyRecoveryInterest());
    }

    @Test
    void partiallyRecoveredLoan_onlyProjectsWhatRemains_numberedFromTheCurrentPosition() {
        CpfLoanApplication loan = disbursedLoan(4, 1);
        // Simulate one real posted principal installment having already happened, directly on the entity -
        // exercising the same "pick up from current live state" path a genuinely mid-recovery loan would.
        loan.setOutstandingBalance(loan.getOutstandingBalance().subtract(loan.getMonthlyRecoveryPrincipal()));
        loan.setRecoveredInstallments(1);
        loanRepository.save(loan);

        CpfLoanProjectedScheduleResponse projection = cpfLoanApplicationService.projectRemainingSchedule(loan.getId());

        var principalRows = projection.installments().stream().filter(r -> r.phase().equals("PRINCIPAL")).toList();
        assertThat(principalRows).hasSize(3); // 4 total, 1 already recovered -> 3 remain
        assertThat(principalRows.get(0).installmentNo()).isEqualTo(2); // numbering continues, not restarted at 1
        assertThat(principalRows.get(2).installmentNo()).isEqualTo(4);
        assertThat(principalRows.get(2).balanceAfter()).isEqualByComparingTo("0.00");
    }

    @Test
    void loanAlreadyInInterestPhase_projectsOnlyInterestInstallments() {
        CpfLoanApplication loan = disbursedLoan(2, 2);
        loan.setOutstandingBalance(BigDecimal.ZERO);
        loan.setRecoveredInstallments(2);
        loan.setRecoveryPhase(CpfLoanRecoveryPhase.INTEREST);
        loanRepository.save(loan);

        CpfLoanProjectedScheduleResponse projection = cpfLoanApplicationService.projectRemainingSchedule(loan.getId());

        assertThat(projection.installments()).allMatch(r -> r.phase().equals("INTEREST"));
        assertThat(projection.installments()).hasSize(2);
    }

    @Test
    void closedLoan_hasNoRemainingInstallments_butIsStillAvailable() {
        CpfLoanApplication loan = disbursedLoan(1, 1);
        loan.setOutstandingBalance(BigDecimal.ZERO);
        loan.setOutstandingInterest(BigDecimal.ZERO);
        loan.setRecoveryPhase(CpfLoanRecoveryPhase.CLOSED);
        loanRepository.save(loan);

        CpfLoanProjectedScheduleResponse projection = cpfLoanApplicationService.projectRemainingSchedule(loan.getId());

        assertThat(projection.available()).isTrue();
        assertThat(projection.installments()).isEmpty();
    }

    @Test
    void notYetDisbursedLoan_isExplicitlyUnavailable_notAFabricatedSchedule() {
        CpfLoanApplicationResponse applied = cpfLoanApplicationService.applyLoan(
                new CpfLoanApplicationRequest(employee.getId(), CpfLoanType.REFUNDABLE_LOAN, "HOUSING",
                        new BigDecimal("5000.00"), 2, "Not yet disbursed"), null);

        CpfLoanProjectedScheduleResponse projection = cpfLoanApplicationService.projectRemainingSchedule(applied.id());

        assertThat(projection.available()).isFalse();
        assertThat(projection.unavailableReason()).isNotBlank();
        assertThat(projection.installments()).isEmpty();
    }
}
