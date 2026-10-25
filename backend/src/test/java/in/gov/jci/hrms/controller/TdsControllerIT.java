package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.security.JwtRoleConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payroll Workspace TDS tab: HTTP RBAC and override-reason enforcement for TdsController. Same
 * JwtRoleConverter-backed jwtWithRole() approach as PayrollBatchDisbursalSecurityIT - TdsController's
 * VIEW/PREPARE strings list roles directly in hasAnyRole(...) (copied verbatim from
 * PayrollBatchController), so a DB-only UserRoleAssignment grant with no matching JWT
 * realm_access.roles claim would not satisfy them.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TdsControllerIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);
    private static final String BASE = "/api/v1/payroll/tds";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private ObjectMapper objectMapper;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("TDSIT-D" + n, "TDS Controller IT Dept " + n));
        desig = designations.save(new Designation("TDSIT Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZTDI" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("TDSI" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFTDSI" + n,
                n + "@tdsi.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private RequestPostProcessor jwtWithNoRole(Employee e) {
        return jwt().jwt(j -> j.subject("tdsi-" + e.getId()).claim("employee_id", e.getId()));
    }

    private RequestPostProcessor jwtWithRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("tdsi-" + e.getId()).claim("employee_id", e.getId())
                        .claim("realm_access", Map.of("roles", List.of(roleCode))))
                .authorities(new JwtRoleConverter());
    }

    @Test
    void noRole_cannotViewOrOverride() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        Employee subject = freshEmployee("SUBJ1");

        mvc.perform(get(BASE + "/employees/" + subject.getId()).param("financialYear", "2026-2027").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithNoRole(noAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody("2026-2027", 6, 2026, "1500.00", "1800.00", "Valid override reason text", "MONTH_ONLY")))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canViewAndOverride_fullYearBreakdown() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        Employee subject = freshEmployee("SUBJ2");
        // A 4-digit year (financial_year is VARCHAR(10), i.e. "YYYY-YYYY" exactly) that won't collide
        // with payroll_batches' own UNIQUE (sal_month, sal_year) used by other, unrelated test classes.
        int year = 2950 + (SEQ.incrementAndGet() % 40);
        String fy = year + "-" + (year + 1);
        payrollBatchRepository.save(new PayrollBatch("PB-TDSIT-" + subject.getId(), 6, year, fy));

        mvc.perform(get(BASE + "/employees/" + subject.getId()).param("financialYear", fy).with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months.length()").value(12));

        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody(fy, 6, year, "1500.00", "1800.00", "Valid override reason text", "MONTH_ONLY")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedBy").value(hrAdminBill.getFullName()));
    }

    @Test
    void override_reasonShorterThanTenCharsAfterTrim_is400() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB2");
        Employee subject = freshEmployee("SUBJ3");

        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody("2026-2027", 6, 2026, "1500.00", "1800.00", "   short   ", "MONTH_ONLY")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void override_reasonTenCharsAfterTrim_isAccepted() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB3");
        Employee subject = freshEmployee("SUBJ4");

        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody("2026-2027", 7, 2026, "1500.00", "1800.00", "  1234567890  ", "MONTH_ONLY")))
                .andExpect(status().isOk());
    }

    private String overrideBody(String fy, int month, int year, String calculated, String overridden, String reason, String scope) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "financialYear", fy,
                "payrollMonth", month,
                "payrollYear", year,
                "calculatedAmount", calculated,
                "overriddenAmount", overridden,
                "overrideReason", reason,
                "scope", scope));
    }
}
