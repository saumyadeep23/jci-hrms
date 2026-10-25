package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payroll Workspace Finance Disbursal tab (2026-10-17): HTTP RBAC for PayrollBatchController's
 * /finance-approve and /disburse endpoints, proving the fix for the gap the user's own spec called
 * out - HR_ADMIN_BILL could previously call /disburse directly (DISBURSE was role-only, no permission
 * escape hatch) despite being meant to only view disbursal status. DISBURSE/FINANCE_APPROVE are pure
 * hasAnyRole(...) SpEL with no @rbac.hasPermission fallback, and JwtRoleConverter derives ROLE_*
 * authorities solely from the JWT's own realm_access.roles claim (not from any DB role-assignment
 * lookup per request - that only happens at real login time, via LocalJwtMinter) - so, unlike
 * permission-gated controllers, these roles must be set directly as a realm_access claim here rather
 * than via UserRoleAssignmentRepository.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PayrollBatchDisbursalSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 700_000);
    private static final String BASE = "/api/v1/payroll/batches";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private PayrollBatchRepository payrollBatchRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("PBDS-D" + n, "Payroll Batch Disbursal Security Dept " + n));
        desig = designations.save(new Designation("PBDS Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZPBD" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("PBDS" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFPBDS" + n,
                n + "@pbds.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    /** No realm_access.roles claim at all - the "authenticated but holds none of these roles" case. */
    private RequestPostProcessor jwtWithNoRole(Employee e) {
        return jwt().jwt(j -> j.subject("pbds-" + e.getId()).claim("employee_id", e.getId()));
    }

    /**
     * .authorities(new JwtRoleConverter()) tells the spring-security-test jwt() post-processor to
     * actually run the app's own JwtRoleConverter against the fabricated token's realm_access.roles
     * claim, exactly as SecurityConfig.jwtAuthenticationConverter() does for a real request - without
     * this, jwt() builds the Authentication's GrantedAuthorities itself (SCOPE_*-style defaults) and
     * never looks at realm_access at all, so a bare .claim("realm_access", ...) is silently ignored.
     */
    private RequestPostProcessor jwtWithRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("pbds-" + e.getId()).claim("employee_id", e.getId())
                        .claim("realm_access", Map.of("roles", List.of(roleCode))))
                .authorities(new JwtRoleConverter());
    }

    /** Distinct (sal_month, sal_year) per call - payroll_batches has a unique constraint on that pair across the whole shared test DB, not just within this test class. */
    private PayrollBatch hrFinalizedBatch(String tag) {
        int n = SEQ.incrementAndGet();
        PayrollBatch batch = new PayrollBatch("PB-PBDS-" + tag + n, 1, n, "2026-2027");
        batch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        return payrollBatchRepository.save(batch);
    }

    @Test
    void hrAdminBill_canViewBatchButCannotFinanceApproveOrDisburse() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        PayrollBatch batch = hrFinalizedBatch("HAB");

        mvc.perform(get(BASE).with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/" + batch.getId() + "/edit-logs").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))).andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + batch.getId() + "/finance-approve").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + batch.getId() + "/disburse").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isForbidden());
    }

    @Test
    void financeAdmin_canFinanceApproveAndThenDisburse() throws Exception {
        Employee financeAdmin = freshEmployee("FA");
        PayrollBatch batch = hrFinalizedBatch("FA");

        mvc.perform(post(BASE + "/" + batch.getId() + "/finance-approve")
                        .param("remarks", "Reviewed and approved")
                        .with(jwtWithRole(financeAdmin, "FINANCE_ADMIN")))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + batch.getId() + "/disburse")
                        .param("voucherRefNo", "VCH-PBDS-1")
                        .with(jwtWithRole(financeAdmin, "FINANCE_ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void finAdminDisb_canDisburseDirectlyFromHrFinalized() throws Exception {
        Employee finAdminDisb = freshEmployee("FAD");
        PayrollBatch batch = hrFinalizedBatch("FAD");

        mvc.perform(post(BASE + "/" + batch.getId() + "/disburse").with(jwtWithRole(finAdminDisb, "FIN_ADMIN_DISB")))
                .andExpect(status().isOk());
    }

    @Test
    void noRole_cannotFinanceApproveOrDisburse() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        PayrollBatch batch = hrFinalizedBatch("NOACC");

        mvc.perform(post(BASE + "/" + batch.getId() + "/finance-approve").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + batch.getId() + "/disburse").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
    }
}
