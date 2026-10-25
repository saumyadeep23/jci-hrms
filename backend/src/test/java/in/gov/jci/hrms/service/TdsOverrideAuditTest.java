package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TdsOverrideAuditResponse;
import in.gov.jci.hrms.dto.TdsOverrideRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.TaxOverrideScope;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollTaxOverrideRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Payroll Workspace TDS tab's immutable audit trail (V245) for payroll_tax_overrides, which (see
 * TdsService's own javadoc) only ever holds the CURRENT override per employee/month - this proves
 * the SEPARATE payroll_tax_override_audit table captures every CREATE/REPLACE/CANCEL action without
 * ever losing one to a later action against the same month, while the live table's own
 * UNIQUE(employee_id, payroll_year, payroll_month) constraint stays intact and unaffected.
 */
@SpringBootTest
@Transactional
class TdsOverrideAuditTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 910_000);

    @Autowired private TdsService tdsService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollTaxOverrideRepository overrideRepository;

    private Employee employee;
    private String financialYear;
    private int payrollYear;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        Department department = departmentRepository.save(new Department("TDSAUD" + n, "TDS Override Audit Test Dept " + n));
        Designation designation = designationRepository.save(new Designation("TDS Override Audit Test Officer " + n));
        employee = employeeRepository.save(new Employee("EMP-TDSAUD-" + n, "Priya", "Nair",
                "priya.nair.tdsaud" + n + "@example.com", LocalDate.of(1989, 5, 20), department, designation));
        payrollYear = 2800 + n % 1000;
        financialYear = payrollYear + "-" + (payrollYear + 1);
    }

    private TdsOverrideRequest overrideRequest(BigDecimal calculated, BigDecimal overridden, String reason) {
        return new TdsOverrideRequest(financialYear, 6, payrollYear, calculated, overridden, reason, TaxOverrideScope.MONTH_ONLY);
    }

    @Test
    void firstOverride_writesCreateAuditRow_withNullOldAmount() {
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Initial override reason"), "Officer A");

        List<TdsOverrideAuditResponse> history = tdsService.auditHistory(employee.getId(), financialYear);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).actionType()).isEqualTo("CREATE");
        assertThat(history.get(0).oldAmount()).isNull();
        assertThat(history.get(0).newAmount()).isEqualByComparingTo("1200.00");
        assertThat(history.get(0).actor()).isEqualTo("Officer A");
    }

    @Test
    void secondOverrideOnSameMonth_writesReplaceAuditRow_liveTableStillHasExactlyOneRow() {
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Initial override reason"), "Officer A");
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1500.00"), "Corrected override reason"), "Officer B");

        List<TdsOverrideAuditResponse> history = tdsService.auditHistory(employee.getId(), financialYear);
        assertThat(history).hasSize(2);
        // newest-first
        assertThat(history.get(0).actionType()).isEqualTo("REPLACE");
        assertThat(history.get(0).oldAmount()).isEqualByComparingTo("1200.00");
        assertThat(history.get(0).newAmount()).isEqualByComparingTo("1500.00");
        assertThat(history.get(0).actor()).isEqualTo("Officer B");
        assertThat(history.get(1).actionType()).isEqualTo("CREATE");

        assertThat(overrideRepository.findByEmployee_IdAndPayrollYearAndPayrollMonth(employee.getId(), payrollYear, 6)).isPresent();
        assertThat(overrideRepository.findByEmployee_IdAndPayrollYearAndPayrollMonth(employee.getId(), payrollYear, 6).get().getOverriddenAmount())
                .isEqualByComparingTo("1500.00");
    }

    @Test
    void cancel_onAMonthWithNoOverride_throws() {
        assertThatThrownBy(() -> tdsService.cancelOverride(employee.getId(), payrollYear, 6, financialYear, "Nothing to cancel here really", "Officer A"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void cancel_onAnOverriddenMonth_deletesLiveRowAndWritesCancelAuditRow() {
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Initial override reason"), "Officer A");

        tdsService.cancelOverride(employee.getId(), payrollYear, 6, financialYear, "Reverting to calculated amount", "Officer C");

        assertThat(overrideRepository.findByEmployee_IdAndPayrollYearAndPayrollMonth(employee.getId(), payrollYear, 6)).isEmpty();
        List<TdsOverrideAuditResponse> history = tdsService.auditHistory(employee.getId(), financialYear);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).actionType()).isEqualTo("CANCEL");
        assertThat(history.get(0).oldAmount()).isEqualByComparingTo("1200.00");
        assertThat(history.get(0).newAmount()).isNull();
        assertThat(history.get(0).actor()).isEqualTo("Officer C");
    }

    @Test
    void cancel_reasonShorterThanTenCharsAfterTrim_throws() {
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Initial override reason"), "Officer A");

        assertThatThrownBy(() -> tdsService.cancelOverride(employee.getId(), payrollYear, 6, financialYear, "   short   ", "Officer A"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void auditHistory_ordersNewestFirstAcrossCreateReplaceAndCancel() {
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1200.00"), "Initial override reason"), "Officer A");
        tdsService.override(employee.getId(), overrideRequest(new BigDecimal("1000.00"), new BigDecimal("1500.00"), "Corrected override reason"), "Officer B");
        tdsService.cancelOverride(employee.getId(), payrollYear, 6, financialYear, "Reverting to calculated amount", "Officer C");

        List<TdsOverrideAuditResponse> history = tdsService.auditHistory(employee.getId(), financialYear);
        assertThat(history).hasSize(3);
        assertThat(history.stream().map(TdsOverrideAuditResponse::actionType).toList()).containsExactly("CANCEL", "REPLACE", "CREATE");
    }
}
