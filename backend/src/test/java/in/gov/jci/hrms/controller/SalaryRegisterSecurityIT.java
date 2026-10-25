package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.ReportActivityLogService;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payroll Workspace Salary Register tab: HTTP RBAC for SalaryRegisterController. VIEW has a real
 * @rbac.hasPermission fallback (unlike PayrollBatchController's DISBURSE/FINANCE_APPROVE), so - same
 * as TravelClaimFinanceApprovalSecurityIT - a DB-backed role actually seeded in `roles`
 * (V94__rbac_core_schema.sql) works here via UserRoleAssignmentRepository; this does NOT need the
 * JWT realm_access.roles claim trick PayrollBatchDisbursalSecurityIT required for its pure
 * hasAnyRole(...)-only endpoints.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SalaryRegisterSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);
    private static final String BASE = "/api/v1/payroll/salary-register";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private ApplicationUserRepository users;
    @Autowired private UserRoleAssignmentRepository roleAssignments;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private ReportActivityLogService reportActivityLogService;

    private final List<Long> grants = new ArrayList<>();
    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("SRSEC-D" + n, "Salary Register Security Dept " + n));
        desig = designations.save(new Designation("SRSEC Officer " + n));
    }

    @AfterEach
    void cleanUp() {
        grants.forEach(id ->
                roleAssignments.findById(id).ifPresent(a -> {
                    if (a.getRevokedAt() == null) {
                        a.revoke(null, "SRSEC security IT cleanup");
                        roleAssignments.save(a);
                    }
                }));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZSRS" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("SRSEC" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFSRSEC" + n,
                n + "@srsec.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private void grantRole(Employee e, String roleCode) {
        ApplicationUser u = users.save(new ApplicationUser(e, "srsec-" + roleCode.toLowerCase() + "-" + e.getId()));
        Long grantId = roleAssignments.save(new UserRoleAssignment(u, roleCode, ScopeType.ALL_JCI, null, null)).getId();
        grants.add(grantId);
    }

    private RequestPostProcessor jwtFor(Employee e) {
        return jwt().jwt(j -> j.subject("srsec-" + e.getId()).claim("employee_id", e.getId()));
    }

    @Test
    void unauthenticated_is401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void noRole_cannotView() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        mvc.perform(get(BASE).with(jwtFor(noAccess))).andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canViewAndExport() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        grantRole(hrAdminBill, "HR_ADMIN_BILL");

        mvc.perform(get(BASE).with(jwtFor(hrAdminBill))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/export").param("format", "CSV").with(jwtFor(hrAdminBill))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/export").param("format", "XLSX").with(jwtFor(hrAdminBill))).andExpect(status().isOk());
    }

    @Test
    void export_writesAReportActivityLogEntryForEachCall() throws Exception {
        Employee hrAdminBill = freshEmployee("RALOG");
        grantRole(hrAdminBill, "HR_ADMIN_BILL");
        long before = reportActivityLogService.search(ReportActivityType.SALARY_REGISTER_EXPORT, null, hrAdminBill.getId(), null, null,
                PageRequest.of(0, 100)).getTotalElements();

        mvc.perform(get(BASE + "/export").param("format", "CSV").with(jwtFor(hrAdminBill))).andExpect(status().isOk());

        long after = reportActivityLogService.search(ReportActivityType.SALARY_REGISTER_EXPORT, null, hrAdminBill.getId(), null, null,
                PageRequest.of(0, 100)).getTotalElements();
        org.assertj.core.api.Assertions.assertThat(after).isEqualTo(before + 1);
    }
}
