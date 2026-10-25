package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TdsOverrideRequest;
import in.gov.jci.hrms.dto.TdsOverrideResponse;
import in.gov.jci.hrms.dto.TdsYtdResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.SalaryTdsEntry;
import in.gov.jci.hrms.entity.SalaryTdsEntryStatus;
import in.gov.jci.hrms.entity.TaxOverrideScope;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.GovernedTdsEntryLockedException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.SalaryTdsEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real-DB integration test (same pattern as CpfLedgerSyncServiceTest) for the Payroll Workspace TDS
 * tab's backend - proves the monthly breakdown reads the real posted Head 40 amount rather than
 * recomputing, that an override row wins the YTD contribution for its month, that the override write
 * path enforces the real chk_override_reason_minlen constraint (>= 10 chars after trim), and that a
 * second override for an already-overridden month replaces the row rather than violating
 * payroll_tax_overrides' own UNIQUE (employee_id, payroll_year, payroll_month) constraint (V69/B117) -
 * this table has no room for more than one override per employee per month, so "history" here means
 * the current override per month, not a change log.
 */
@SpringBootTest
@Transactional
class TdsServiceTest {

    // A unique, far-future (startYear, startYear+1) pair per test-suite run - payroll_batches has its
    // own UNIQUE (sal_month, sal_year) constraint shared across the whole test DB, and several other
    // suites (CpfLedgerSyncServiceTest, TdsControllerIT) already hardcode common months within 2026.
    private static final int START_YEAR = 2900 + (int) (System.currentTimeMillis() % 1000);
    private static final String FINANCIAL_YEAR = START_YEAR + "-" + (START_YEAR + 1);

    @Autowired private TdsService tdsService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository recordRepository;
    @Autowired private PayrollMonthlyHeadItemRepository headItemRepository;
    @Autowired private SalaryTdsEntryRepository salaryTdsEntryRepository;

    private static final AtomicInteger SEQ = new AtomicInteger(0);
    private Employee employee;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        Department department = departmentRepository.save(new Department("TDSSVC" + n, "TDS Service Test Dept " + n));
        Designation designation = designationRepository.save(new Designation("TDS Service Test Officer " + n));
        employee = employeeRepository.save(new Employee("EMP-TDSSVC-" + n, "Anjali", "Roy",
                "anjali.roy.tdssvc" + n + "@example.com", LocalDate.of(1988, 4, 10), department, designation));
    }

    /** month is a real calendar month (1-12); year is START_YEAR or START_YEAR+1 depending on which half of the FY it falls in. */
    private PayrollMonthlyRecord recordFor(int month, int year) {
        PayrollBatch batch = payrollBatchRepository.save(new PayrollBatch("BATCH-TDSSVC-" + month + "-" + year, month, year, FINANCIAL_YEAR));
        return recordRepository.save(new PayrollMonthlyRecord(batch, employee, employee.getEmployeeCode(), month, year, "01", "MGR", "X", "IDA", 30));
    }

    private void postTds(PayrollMonthlyRecord record, BigDecimal amount) {
        headItemRepository.save(new PayrollMonthlyHeadItem(record, 40, amount));
    }

    @Test
    void monthlyBreakdown_readsPostedHeadAmount_noOverride() {
        PayrollMonthlyRecord april = recordFor(4, START_YEAR);
        postTds(april, new BigDecimal("1500.00"));

        TdsYtdResponse response = tdsService.monthlyBreakdown(employee.getId(), FINANCIAL_YEAR);

        assertThat(response.months()).hasSize(12);
        var aprilRow = response.months().stream().filter(m -> m.payrollMonth() == 4 && m.payrollYear() == START_YEAR).findFirst().orElseThrow();
        assertThat(aprilRow.batchExists()).isTrue();
        assertThat(aprilRow.postedTdsAmount()).isEqualByComparingTo("1500.00");
        assertThat(aprilRow.hasOverride()).isFalse();
        assertThat(response.ytdTotal()).isEqualByComparingTo("1500.00");
    }

    @Test
    void monthlyBreakdown_overrideWinsYtdContributionForItsMonth() {
        PayrollMonthlyRecord april = recordFor(4, START_YEAR);
        postTds(april, new BigDecimal("1500.00"));
        PayrollMonthlyRecord may = recordFor(5, START_YEAR);
        postTds(may, new BigDecimal("1500.00"));

        tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 4, START_YEAR,
                new BigDecimal("1500.00"), new BigDecimal("1800.00"), "Correction per revised Form-16 projection", TaxOverrideScope.MONTH_ONLY), "Bill Officer");

        TdsYtdResponse response = tdsService.monthlyBreakdown(employee.getId(), FINANCIAL_YEAR);

        var aprilRow = response.months().stream().filter(m -> m.payrollMonth() == 4 && m.payrollYear() == START_YEAR).findFirst().orElseThrow();
        assertThat(aprilRow.hasOverride()).isTrue();
        assertThat(aprilRow.postedTdsAmount()).isEqualByComparingTo("1500.00");
        assertThat(aprilRow.overrideCalculatedAmount()).isEqualByComparingTo("1500.00");
        assertThat(aprilRow.overrideOverriddenAmount()).isEqualByComparingTo("1800.00");
        // April override (1800) + May posted, no override (1500) = 3300
        assertThat(response.ytdTotal()).isEqualByComparingTo("3300.00");
    }

    @Test
    void override_shortReason_throwsEvenIfWhitespacePadded() {
        recordFor(6, START_YEAR);

        assertThatThrownBy(() -> tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 6, START_YEAR,
                        new BigDecimal("1500.00"), new BigDecimal("1800.00"), "   short   ", TaxOverrideScope.MONTH_ONLY), "Bill Officer"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void override_secondCallForSameMonth_replacesPriorRowRatherThanViolatingUniqueConstraint() {
        recordFor(7, START_YEAR);

        tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 7, START_YEAR,
                new BigDecimal("1000.00"), new BigDecimal("1100.00"), "First correction for this month", TaxOverrideScope.MONTH_ONLY), "Bill Officer");
        tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 7, START_YEAR,
                new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Second correction supersedes the first", TaxOverrideScope.MONTH_ONLY), "Bill Officer");

        var history = tdsService.overrideHistory(employee.getId(), FINANCIAL_YEAR);

        assertThat(history).hasSize(1); // the table allows only one row per (employee, year, month) - the second call replaced the first
        assertThat(history.get(0).overriddenAmount()).isEqualByComparingTo("1200.00");
        assertThat(history.get(0).overrideReason()).isEqualTo("Second correction supersedes the first");
        TdsOverrideResponse current = history.get(0);
        assertThat(current.appliedBy()).isEqualTo("Bill Officer");
    }

    @Test
    void override_blockedOnceAnyGovernedEntryExistsForThatMonth_prepared() {
        PayrollMonthlyRecord august = recordFor(8, START_YEAR);
        postTds(august, new BigDecimal("1500.00"));
        salaryTdsEntryRepository.save(preparedGovernedEntry(august, new BigDecimal("1500.00")));

        assertThatThrownBy(() -> tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 8, START_YEAR,
                        new BigDecimal("1500.00"), new BigDecimal("1800.00"), "Attempted legacy correction", TaxOverrideScope.MONTH_ONLY), "Bill Officer"))
                .isInstanceOf(GovernedTdsEntryLockedException.class);
    }

    @Test
    void override_blockedOnceAnyGovernedEntryExistsForThatMonth_approved() {
        PayrollMonthlyRecord september = recordFor(9, START_YEAR);
        postTds(september, new BigDecimal("1500.00"));
        SalaryTdsEntry approved = preparedGovernedEntry(september, new BigDecimal("1500.00"));
        approved.setStatus(SalaryTdsEntryStatus.APPROVED);
        salaryTdsEntryRepository.save(approved);

        assertThatThrownBy(() -> tdsService.cancelOverride(employee.getId(), START_YEAR, 9, FINANCIAL_YEAR, "Attempted legacy cancel", "Bill Officer"))
                .isInstanceOf(GovernedTdsEntryLockedException.class);
    }

    @Test
    void override_stillWorks_forAMonthTheGovernedWorkflowHasNeverTouched() {
        PayrollMonthlyRecord october = recordFor(10, START_YEAR);
        postTds(october, new BigDecimal("1500.00"));

        TdsOverrideResponse response = tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 10, START_YEAR,
                new BigDecimal("1500.00"), new BigDecimal("1800.00"), "Ordinary legacy correction, untouched month", TaxOverrideScope.MONTH_ONLY), "Bill Officer");

        assertThat(response.overriddenAmount()).isEqualByComparingTo("1800.00");
    }

    /**
     * A legacy override can predate governance (created before any SalaryTdsEntry existed for that
     * month - requireUngoverned() only blocks NEW/changed overrides once governed, it doesn't purge
     * an older one). Once a governed entry is later APPROVED, the YTD total must prefer ITS figure
     * over that stale override - this is the "approved payroll deduction shown consistently" rule.
     * The per-row postedTdsAmount field, however, stays the raw Head 40 figure regardless (see
     * monthlyBreakdown_overrideWinsYtdContributionForItsMonth's own contract) - approve() keeps Head
     * 40 in sync with the governed figure for real in production; this test fakes the entry directly
     * via the repository, so Head 40 here deliberately stays whatever postTds() set it to.
     */
    @Test
    void monthlyBreakdown_ytdTotal_prefersApprovedGovernedEntry_overAStaleLegacyOverride() {
        PayrollMonthlyRecord november = recordFor(11, START_YEAR);
        postTds(november, new BigDecimal("1500.00"));
        tdsService.override(employee.getId(), new TdsOverrideRequest(FINANCIAL_YEAR, 11, START_YEAR,
                new BigDecimal("1500.00"), new BigDecimal("1600.00"), "Pre-governance legacy correction", TaxOverrideScope.MONTH_ONLY), "Bill Officer");
        SalaryTdsEntry approved = preparedGovernedEntry(november, new BigDecimal("1700.00"));
        approved.setStatus(SalaryTdsEntryStatus.APPROVED);
        salaryTdsEntryRepository.save(approved);

        TdsYtdResponse response = tdsService.monthlyBreakdown(employee.getId(), FINANCIAL_YEAR);

        var novemberRow = response.months().stream().filter(m -> m.payrollMonth() == 11 && m.payrollYear() == START_YEAR).findFirst().orElseThrow();
        assertThat(novemberRow.postedTdsAmount()).isEqualByComparingTo("1500.00"); // raw Head 40, unaffected
        assertThat(response.ytdTotal()).isEqualByComparingTo("1700.00"); // governed figure wins over the stale 1600 override
    }

    private SalaryTdsEntry preparedGovernedEntry(PayrollMonthlyRecord record, BigDecimal finalTds) {
        return new SalaryTdsEntry(record.getBatch(), record.getBatch().getRunVersion(), employee, FINANCIAL_YEAR,
                record.getMonth(), record.getYear(), TaxRegimeType.NEW, true, finalTds, finalTds, null, null, null,
                employee, java.time.Instant.now());
    }
}
