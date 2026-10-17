package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcReportSummary;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-9 Report integration tests.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LtcReportIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 800_000);

    @Autowired MockMvc mvc;
    @Autowired LtcReportService reportService;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;
    private Employee hrEmployee;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = deptRepo.save(new Department("RPT-D" + n, "Report Dept " + n));
        desig = designationRepo.save(new Designation("Report Officer " + n));

        Employee e = new Employee("RPT-" + n, "Report" + n, "User",
                n + "rpt@test.test", LocalDate.of(1980, 5, 10), dept, desig);
        e.setPanNumber("RPTAN" + String.format("%04d", n % 10000) + "P");
        e.setCpfAcNo("CPF-RPT-" + n);
        hrEmployee = employeeRepo.save(e);

        ApplicationUser u = userRepo.save(new ApplicationUser(hrEmployee, "rpt-" + n));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN", "ALL_JCI", null);
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_REPORT_VIEW");
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asHr() {
        return jwt().jwt(j -> j.subject("rpt-" + hrEmployee.getId()).claim("employee_id", hrEmployee.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    // ── DB isolation ───────────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── tc_rpt01: summary returns expected structure ──────────────────────────

    @Test
    void tc_rpt01_summaryHasExpectedStructure() {
        LtcReportSummary summary = reportService.buildSummary();

        assertThat(summary).isNotNull();
        assertThat(summary.getEntitlementByStatus()).isNotNull();
        assertThat(summary.getApplicationByStatus()).isNotNull();
        assertThat(summary.getPendingWorkflowCount()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getPendingWithdrawalApprovals()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getCarryForwardAvailableCount()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getCarryForwardExpiredCount()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getOrdinaryExpiredCount()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getServiceBookHandoffFailures()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getTadaHandoffPending()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getApplicationByLtcType()).isNotNull();
        assertThat(summary.getEntitlementByBlock()).isNotNull();
    }

    // ── tc_rpt02: HTTP endpoint returns 200 with correct JSON keys ────────────

    @Test
    void tc_rpt02_summaryEndpointOk() throws Exception {
        mvc.perform(get("/api/v1/ltc/reports/summary").with(asHr()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entitlementByStatus").exists())
                .andExpect(jsonPath("$.applicationByStatus").exists())
                .andExpect(jsonPath("$.pendingWorkflowCount").isNumber())
                .andExpect(jsonPath("$.pendingWithdrawalApprovals").isNumber())
                .andExpect(jsonPath("$.serviceBookHandoffFailures").isNumber())
                .andExpect(jsonPath("$.tadaHandoffPending").isNumber());
    }

    // ── tc_rpt03: carry-forward counts non-negative ───────────────────────────

    @Test
    void tc_rpt03_carryForwardCountsNonNegative() {
        LtcReportSummary summary = reportService.buildSummary();
        assertThat(summary.getCarryForwardAvailableCount()).isGreaterThanOrEqualTo(0);
        assertThat(summary.getCarryForwardExpiredCount()).isGreaterThanOrEqualTo(0);
    }

    // ── tc_rpt04: missing permission → 403 ────────────────────────────────────

    @Test
    void tc_rpt04_missingPermissionForbidden() throws Exception {
        mvc.perform(get("/api/v1/ltc/reports/summary")
                .with(jwt().jwt(j -> j.subject("nobody"))))
                .andExpect(status().isForbidden());
    }

    // ── tc_rpt05: no financial data exposed ───────────────────────────────────

    @Test
    void tc_rpt05_noFinancialDataInSummary() throws Exception {
        String body = mvc.perform(get("/api/v1/ltc/reports/summary").with(asHr()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // Ensure no TA/DA financial fields leak through
        assertThat(body).doesNotContain("fare").doesNotContain("reimburse").doesNotContain("claim");
    }
}
