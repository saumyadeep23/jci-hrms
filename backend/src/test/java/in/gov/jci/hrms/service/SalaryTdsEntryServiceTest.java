package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SalaryTdsEntryResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollMonthlyTdsComputation;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.CalculationInProgressException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyTdsComputationRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryAuditRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import in.gov.jci.hrms.repository.ViewEmployeeTaxYtdAggregateRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SalaryTdsEntryServiceTest {

    @Mock private PayrollBatchRepository payrollBatchRepository;
    @Mock private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    @Mock private PayrollMonthlyHeadItemRepository payrollMonthlyHeadItemRepository;
    @Mock private PayrollMonthlyTdsComputationRepository payrollMonthlyTdsComputationRepository;
    @Mock private SalaryTdsEntryRepository salaryTdsEntryRepository;
    @Mock private SalaryTdsEntryAuditRepository salaryTdsEntryAuditRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private ViewEmployeeTaxYtdAggregateRepository ytdAggregateRepository;
    @Mock private PayrollBatchCalculationAttemptRepository payrollBatchCalculationAttemptRepository;
    @Mock private RbacSecurity rbacSecurity;
    @Mock private Authentication authentication;

    private SalaryTdsEntryService service;

    private PayrollBatch batch;
    private Employee employee;
    private Employee preparer;
    private Employee checker;
    private PayrollMonthlyRecord record;
    private PayrollMonthlyTdsComputation computation;

    @BeforeEach
    void setUp() {
        service = new SalaryTdsEntryService(payrollBatchRepository, payrollMonthlyRecordRepository, payrollMonthlyHeadItemRepository,
                payrollMonthlyTdsComputationRepository, salaryTdsEntryRepository, salaryTdsEntryAuditRepository, employeeRepository,
                ytdAggregateRepository, payrollBatchCalculationAttemptRepository, rbacSecurity);

        batch = new PayrollBatch("BATCH-2026-08", 8, 2026, "2026-2027");
        ReflectionTestUtils.setField(batch, "id", 100L);
        batch.setStatus(PayrollBatchStatus.CALCULATED);

        Department dept = new Department("ENG", "Engineering");
        Designation desg = new Designation("Manager");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2020, 1, 15), dept, desg);
        ReflectionTestUtils.setField(employee, "id", 1L);

        preparer = new Employee("EMP-900", "Preparer", "One", "prep@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(preparer, "id", 900L);
        checker = new Employee("EMP-901", "Checker", "Two", "chk@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(checker, "id", 901L);

        record = new PayrollMonthlyRecord(batch, employee, "EMP-001", 8, 2026, "KOL", "MGR", "X", "IDA", 31);
        ReflectionTestUtils.setField(record, "tranId", 5000L);
        record.setTotalDeductions(new BigDecimal("1000.00"));
        record.setNetAmount(new BigDecimal("40000.00"));

        computation = new PayrollMonthlyTdsComputation(batch, 1, employee, "2026-2027", 8, 2026,
                new BigDecimal("5000.00"), new BigDecimal("5000.00"), TaxRegimeType.NEW, true, new BigDecimal("600000.00"), new BigDecimal("30000.00"));

        when(payrollBatchRepository.lockForUpdate(100L)).thenReturn(Optional.of(batch));
        when(payrollBatchCalculationAttemptRepository.existsByPayrollBatch_IdAndStatusIn(any(), any())).thenReturn(false);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
        when(employeeRepository.findById(900L)).thenReturn(Optional.of(preparer));
        when(employeeRepository.findById(901L)).thenReturn(Optional.of(checker));
        when(payrollMonthlyTdsComputationRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1))
                .thenReturn(Optional.of(computation));
        when(payrollMonthlyRecordRepository.findByBatch_IdAndEmployee_Id(100L, 1L)).thenReturn(Optional.of(record));
    }

    @Test
    void prepare_withNoAdjustment_createsEntryEqualToCalculated() {
        SalaryTdsEntryResponse response = service.prepare(100L, 1L, null, null, 900L);

        assertThat(response.calculatedTds()).isEqualByComparingTo("5000.00");
        assertThat(response.finalTds()).isEqualByComparingTo("5000.00");
        assertThat(response.status()).isEqualTo("PREPARED");
    }

    @Test
    void prepare_withAdjustment_butNoReason_throws() {
        assertThatThrownBy(() -> service.prepare(100L, 1L, new BigDecimal("4500.00"), null, 900L))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void prepare_withAdjustment_andValidReason_setsFinalTdsDifferentFromCalculated() {
        SalaryTdsEntryResponse response = service.prepare(100L, 1L, new BigDecimal("4500.00"), "manual correction by HR", 900L);

        assertThat(response.calculatedTds()).isEqualByComparingTo("5000.00");
        assertThat(response.finalTds()).isEqualByComparingTo("4500.00");
    }

    @Test
    void prepare_whenCalculationInProgress_throws() {
        when(payrollBatchCalculationAttemptRepository.existsByPayrollBatch_IdAndStatusIn(any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.prepare(100L, 1L, null, null, 900L))
                .isInstanceOf(CalculationInProgressException.class);
    }

    @Test
    void prepare_whenBatchNotCalculated_throws() {
        batch.setStatus(PayrollBatchStatus.DRAFT);

        assertThatThrownBy(() -> service.prepare(100L, 1L, null, null, 900L))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void approve_byDifferentChecker_succeeds_andWritesBackHead40AndTotals() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("4500.00"), "adjustment");
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));
        when(rbacSecurity.hasPermissionInScope(authentication, "TDS_SALARY_APPROVE", 1L)).thenReturn(true);
        PayrollMonthlyHeadItem existingHead = new PayrollMonthlyHeadItem(record, 40, new BigDecimal("5000.00"));
        when(payrollMonthlyHeadItemRepository.findByRecord_TranIdAndHeadCount(5000L, 40)).thenReturn(Optional.of(existingHead));

        SalaryTdsEntryResponse response = service.approve(10L, 901L, authentication);

        assertThat(response.status()).isEqualTo("APPROVED");
        // delta = newTdsAmount(4500) - oldHead40Amount(5000) = -500
        assertThat(record.getTotalDeductions()).isEqualByComparingTo("500.00"); // 1000 - 500
        assertThat(record.getNetAmount()).isEqualByComparingTo("40500.00"); // 40000 + 500
        assertThat(batch.getTotalDeductions()).isEqualByComparingTo("-500.00"); // 0 - 500
        assertThat(batch.getTotalNet()).isEqualByComparingTo("500.00"); // 0 + 500
    }

    @Test
    void approve_bySamePersonWhoPrepared_isAllowed_selfApprovalExplicitlyPermitted() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("5000.00"), null);
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));
        when(rbacSecurity.hasPermissionInScope(authentication, "TDS_SALARY_APPROVE", 1L)).thenReturn(true);

        SalaryTdsEntryResponse response = service.approve(10L, 900L, authentication);

        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.approvedByName()).isEqualTo(preparer.getFullName());
        assertThat(response.preparedByName()).isEqualTo(preparer.getFullName());
    }

    @Test
    void approve_outsideCallerScope_throwsAccessDenied() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("5000.00"), null);
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));
        when(rbacSecurity.hasPermissionInScope(authentication, "TDS_SALARY_APPROVE", 1L)).thenReturn(false);

        assertThatThrownBy(() -> service.approve(10L, 901L, authentication))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    void approve_alreadyApproved_throws() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("5000.00"), null);
        entry.setStatus(SalaryTdsEntryStatus.APPROVED);
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));
        when(rbacSecurity.hasPermissionInScope(authentication, "TDS_SALARY_APPROVE", 1L)).thenReturn(true);

        assertThatThrownBy(() -> service.approve(10L, 901L, authentication))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void reopen_requiresReasonOfAtLeastTenChars() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("4500.00"), "adjustment");
        entry.setStatus(SalaryTdsEntryStatus.APPROVED);
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.reopen(10L, "short", 901L, authentication))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void reopen_restoresHead40ToCalculatedAmount_andReturnsToPrepared() {
        SalaryTdsEntry entry = preparedEntry(new BigDecimal("4500.00"), "adjustment");
        entry.setStatus(SalaryTdsEntryStatus.APPROVED);
        when(salaryTdsEntryRepository.findById(10L)).thenReturn(Optional.of(entry));
        when(rbacSecurity.hasPermissionInScope(authentication, "TDS_SALARY_REOPEN", 1L)).thenReturn(true);
        PayrollMonthlyHeadItem existingHead = new PayrollMonthlyHeadItem(record, 40, new BigDecimal("4500.00"));
        when(payrollMonthlyHeadItemRepository.findByRecord_TranIdAndHeadCount(5000L, 40)).thenReturn(Optional.of(existingHead));

        SalaryTdsEntryResponse response = service.reopen(10L, "reopening for correction review", 901L, authentication);

        assertThat(response.status()).isEqualTo("PREPARED");
        assertThat(response.finalTds()).isEqualByComparingTo("5000.00");
        assertThat(response.calculatedTds()).isEqualByComparingTo("5000.00");
    }

    @Test
    void confirmUnchangedForScope_skipsEmployeesOutsideScope_andAlreadyPrepared() {
        Employee outOfScope = new Employee("EMP-002", "Out", "Scope", "oos@example.com", LocalDate.of(2020, 1, 1),
                new Department("HR", "HR"), new Designation("Clerk"));
        ReflectionTestUtils.setField(outOfScope, "id", 2L);
        PayrollMonthlyRecord other = new PayrollMonthlyRecord(batch, outOfScope, "EMP-002", 8, 2026, "KOL", "CLK", "X", "IDA", 31);
        ReflectionTestUtils.setField(other, "tranId", 5001L);

        when(payrollMonthlyRecordRepository.findByBatch_Id(100L)).thenReturn(List.of(record, other));
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1)).thenReturn(Optional.empty());

        var result = service.confirmUnchangedForScope(100L, ScopedAccess.offices(java.util.Set.of()), 900L);

        // ScopedAccess.offices(empty set) collapses to None - nobody is in scope, so nothing is confirmed.
        assertThat(result.confirmedCount()).isZero();
    }

    private SalaryTdsEntry preparedEntry(BigDecimal finalTds, String reason) {
        SalaryTdsEntry entry = new SalaryTdsEntry(batch, 1, employee, "2026-2027", 8, 2026, TaxRegimeType.NEW, true,
                new BigDecimal("5000.00"), finalTds, reason, null, null, preparer, java.time.Instant.now());
        ReflectionTestUtils.setField(entry, "id", 10L);
        return entry;
    }
}
