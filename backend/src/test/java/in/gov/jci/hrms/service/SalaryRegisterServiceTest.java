package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SalaryRegisterFilter;
import in.gov.jci.hrms.dto.SalaryRegisterRowResponse;
import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real-DB integration test (same pattern as CpfLedgerSyncServiceTest/PayrollBatchCascadeAndReportsTest)
 * for SalaryRegisterService - proves each of the Payroll Workspace Salary Register tab's filters
 * (calendar year, month, financial year, batch status, regional office, employee, salary head) narrows
 * the result set correctly, across two different batches/months for the same employee.
 */
@SpringBootTest
@Transactional
class SalaryRegisterServiceTest {

    private static final int HEAD_CPF = 27;

    @Autowired private SalaryRegisterService salaryRegisterService;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RegionalOfficeRepository regionalOfficeRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository recordRepository;
    @Autowired private PayrollMonthlyHeadItemRepository headItemRepository;

    private Employee employeeA;
    private Employee employeeB;
    private RegionalOffice officeA;
    private PayrollBatch juneBatch;
    private PayrollBatch julyBatch;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("SALREG", "Salary Register Test Dept"));
        Designation designation = designationRepository.save(new Designation("Salary Register Test Officer"));

        // ro_code is constrained to exactly two digits (ck_ro_master_ro_code_format, V20) - not a free-text code.
        // Each test method runs in its own rolled-back transaction (see class-level @Transactional), so a
        // fixed pair is safe here the same way CpfLedgerSyncServiceTest's fixed "EMP-CPFSYNC-1" is.
        officeA = regionalOfficeRepository.save(new RegionalOffice("97", "Salary Register Office One", "West Bengal", CityClass.X, true));
        RegionalOffice officeB = regionalOfficeRepository.save(new RegionalOffice("98", "Salary Register Office Two", "Bihar", CityClass.Y, true));

        // Full constructor with distinct PAN/CPF numbers - the simplified 7-arg Employee(...) constructor
        // hardcodes both ("ABCDE1234F"/"CPF00001"), which collides as soon as two employees use it in the
        // same transaction (see PayrollBatchDisbursalSecurityIT's own note on this exact trap).
        employeeA = employeeRepository.save(new Employee("EMP-SALREG-A", Salutation.MS, "Ananya", "Roy", Gender.FEMALE,
                LocalDate.of(1990, 3, 10), MaritalStatus.SINGLE, "ZSRGA1234Q", "CPFSALREGA",
                "ananya.roy.salreg@example.com", "9100000001", LocalDate.of(2015, 6, 1), department, designation));
        employeeA.setRegionalOffice(officeA);
        employeeA = employeeRepository.save(employeeA);

        employeeB = employeeRepository.save(new Employee("EMP-SALREG-B", Salutation.MR, "Bikram", "Sen", Gender.MALE,
                LocalDate.of(1988, 7, 22), MaritalStatus.SINGLE, "ZSRGB5678Q", "CPFSALREGB",
                "bikram.sen.salreg@example.com", "9100000002", LocalDate.of(2016, 2, 1), department, designation));
        employeeB.setRegionalOffice(officeB);
        employeeB = employeeRepository.save(employeeB);

        juneBatch = payrollBatchRepository.save(new PayrollBatch("BATCH-SALREG-JUN", 6, 2026, "2026-2027"));
        juneBatch.setStatus(PayrollBatchStatus.DISBURSED);
        juneBatch = payrollBatchRepository.save(juneBatch);

        julyBatch = payrollBatchRepository.save(new PayrollBatch("BATCH-SALREG-JUL", 7, 2026, "2026-2027"));
        julyBatch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        julyBatch = payrollBatchRepository.save(julyBatch);

        saveRecord(juneBatch, employeeA, 6, 2026, new BigDecimal("1200.00"));
        saveRecord(juneBatch, employeeB, 6, 2026, new BigDecimal("900.00"));
        saveRecord(julyBatch, employeeA, 7, 2026, new BigDecimal("1250.00"));
    }

    private void saveRecord(PayrollBatch batch, Employee employee, int month, int year, BigDecimal cpfAmount) {
        PayrollMonthlyRecord record = new PayrollMonthlyRecord(batch, employee, employee.getEmployeeCode(), month, year, "01", "MGR", "X", "IDA", 30);
        record.setGrossAmount(new BigDecimal("50000.00"));
        record.setTotalDeductions(new BigDecimal("5000.00"));
        record.setNetAmount(new BigDecimal("45000.00"));
        record = recordRepository.save(record);
        headItemRepository.save(new PayrollMonthlyHeadItem(record, HEAD_CPF, cpfAmount));
    }

    private SalaryRegisterFilter filter(String financialYear, Integer calendarYear, Integer month, Long regionalOfficeId,
                                         Long employeeId, String batchStatus, Integer salaryHead) {
        return new SalaryRegisterFilter(financialYear, calendarYear, month, regionalOfficeId, employeeId, batchStatus, salaryHead);
    }

    @Test
    void noFilters_returnsAllRowsAcrossBothBatches() {
        var page = salaryRegisterService.search(filter(null, null, null, null, null, null, null), PageRequest.of(0, 50));
        assertThat(page.getTotalElements()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void calendarYearAndMonth_narrowsToOneBatch() {
        var page = salaryRegisterService.search(filter(null, 2026, 6, null, null, null, null), PageRequest.of(0, 50));
        List<SalaryRegisterRowResponse> rows = page.getContent();
        assertThat(rows).extracting(SalaryRegisterRowResponse::empCode).containsExactlyInAnyOrder("EMP-SALREG-A", "EMP-SALREG-B");
        assertThat(rows).allSatisfy(r -> assertThat(r.salMonth()).isEqualTo(6));
    }

    @Test
    void financialYear_matchesBothBatches() {
        var page = salaryRegisterService.search(filter("2026-2027", null, null, null, null, null, null), PageRequest.of(0, 50));
        assertThat(page.getContent()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void batchStatus_filtersByLifecycleStatus() {
        var page = salaryRegisterService.search(filter(null, null, null, null, null, "DISBURSED", null), PageRequest.of(0, 50));
        assertThat(page.getContent()).allSatisfy(r -> assertThat(r.batchStatus()).isEqualTo("DISBURSED"));
    }

    @Test
    void regionalOfficeId_filtersToThatOfficesEmployeesOnly() {
        var page = salaryRegisterService.search(filter(null, null, null, officeA.getId(), null, null, null), PageRequest.of(0, 50));
        assertThat(page.getContent()).allSatisfy(r -> assertThat(r.empCode()).isEqualTo("EMP-SALREG-A"));
        assertThat(page.getContent()).hasSize(2); // June + July for employee A
    }

    @Test
    void employeeId_filtersToOneEmployeeAcrossMonths() {
        var page = salaryRegisterService.search(filter(null, null, null, null, employeeA.getId(), null, null), PageRequest.of(0, 50));
        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getContent()).allSatisfy(r -> assertThat(r.empCode()).isEqualTo("EMP-SALREG-A"));
    }

    @Test
    void salaryHead_populatesSelectedHeadAmountOnlyWhenRequested() {
        var withHead = salaryRegisterService.search(filter(null, 2026, 6, null, employeeA.getId(), null, HEAD_CPF), PageRequest.of(0, 50));
        assertThat(withHead.getContent()).hasSize(1);
        assertThat(withHead.getContent().get(0).selectedHeadAmount()).isEqualByComparingTo("1200.00");

        var withoutHead = salaryRegisterService.search(filter(null, 2026, 6, null, employeeA.getId(), null, null), PageRequest.of(0, 50));
        assertThat(withoutHead.getContent().get(0).selectedHeadAmount()).isNull();
    }

    @Test
    void export_isCappedAndReturnsRows() {
        List<SalaryRegisterRowResponse> rows = salaryRegisterService.queryForExport(filter(null, null, null, null, null, null, null));
        assertThat(rows.size()).isLessThanOrEqualTo(SalaryRegisterService.EXPORT_ROW_CAP);
        assertThat(rows).isNotEmpty();
    }
}
