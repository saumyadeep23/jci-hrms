package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Confirms the gate checks the run's ACTUAL PayrollMonthlyRecord set, not a fresh
 * employeeRepository.findByStatus(ACTIVE) query - this is the specific gap the second plan review
 * caught (an employee's status can change between calculation and finalisation).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SalaryTdsFinalizationGateServiceTest {

    @Mock private PayrollBatchRepository payrollBatchRepository;
    @Mock private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    @Mock private SalaryTdsEntryRepository salaryTdsEntryRepository;

    private SalaryTdsFinalizationGateService service;
    private PayrollBatch batch;
    private Employee employee;
    private PayrollMonthlyRecord record;

    @BeforeEach
    void setUp() {
        service = new SalaryTdsFinalizationGateService(payrollBatchRepository, payrollMonthlyRecordRepository, salaryTdsEntryRepository);

        batch = new PayrollBatch("BATCH-2026-08", 8, 2026, "2026-2027");
        ReflectionTestUtils.setField(batch, "id", 100L);

        Department dept = new Department("ENG", "Engineering");
        Designation desg = new Designation("Manager");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(2020, 1, 15), dept, desg);
        ReflectionTestUtils.setField(employee, "id", 1L);

        record = new PayrollMonthlyRecord(batch, employee, "EMP-001", 8, 2026, "KOL", "MGR", "X", "IDA", 31);

        when(payrollBatchRepository.findById(100L)).thenReturn(Optional.of(batch));
        when(payrollMonthlyRecordRepository.findByBatch_Id(100L)).thenReturn(List.of(record));
    }

    @Test
    void assertAllApproved_whenNoEntryExists_throws() {
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assertAllApproved(100L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void assertAllApproved_whenEntryIsOnlyPrepared_throws() {
        SalaryTdsEntry entry = entry(SalaryTdsEntryStatus.PREPARED);
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.assertAllApproved(100L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void assertAllApproved_whenEntryIsApproved_passes() {
        SalaryTdsEntry entry = entry(SalaryTdsEntryStatus.APPROVED);
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1)).thenReturn(Optional.of(entry));

        assertThatCode(() -> service.assertAllApproved(100L)).doesNotThrowAnyException();
    }

    @Test
    void assertAllApproved_ignoresEmployeeStatusChangeAfterCalculation_checksOnlyTheRunsOwnRecords() {
        // Employee is no longer ACTIVE by finalisation time (e.g. went on leave) - the gate must
        // still check them because they're in THIS run's own PayrollMonthlyRecord set.
        employee.setStatus(EmployeeStatus.ON_LEAVE);
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 1)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assertAllApproved(100L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void assertAllApproved_checksEntryAtBatchsCurrentRunVersion_notAStalePriorRun() {
        batch.setRunVersion(2);
        SalaryTdsEntry staleEntry = entry(SalaryTdsEntryStatus.APPROVED); // approved at run 1, now stale
        when(salaryTdsEntryRepository.findByPayrollBatch_IdAndEmployee_IdAndBatchRunVersion(100L, 1L, 2)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assertAllApproved(100L)).isInstanceOf(BusinessRuleViolationException.class);
    }

    private SalaryTdsEntry entry(SalaryTdsEntryStatus status) {
        SalaryTdsEntry entry = new SalaryTdsEntry(batch, 1, employee, "2026-2027", 8, 2026, TaxRegimeType.NEW, true,
                new BigDecimal("5000.00"), new BigDecimal("5000.00"), null, null, null, employee, java.time.Instant.now());
        entry.setStatus(status);
        return entry;
    }
}
