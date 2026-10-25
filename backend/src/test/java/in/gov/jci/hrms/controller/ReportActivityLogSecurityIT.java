package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payroll Workspace History & Audit tab's report-activity filter view (V244) - role restriction for ReportActivityLogController, same VIEW SpEL as PayrollBatchController. */
@SpringBootTest
@AutoConfigureMockMvc
class ReportActivityLogSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 950_000);
    private static final String BASE = "/api/v1/payroll/report-activity-log";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("RALOGSEC-D" + n, "Report Activity Log Security Test Dept " + n));
        desig = designations.save(new Designation("Report Activity Log Security Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZRAL" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("RALOGSEC" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFRALOGSEC" + n,
                n + "@ralogsec.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private RequestPostProcessor jwtWithNoRole(Employee e) {
        return jwt().jwt(j -> j.subject("ralogsec-" + e.getId()).claim("employee_id", e.getId()));
    }

    private RequestPostProcessor jwtWithRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("ralogsec-" + e.getId()).claim("employee_id", e.getId())
                        .claim("realm_access", Map.of("roles", List.of(roleCode))))
                .authorities(new JwtRoleConverter());
    }

    @Test
    void unauthenticated_is401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void noRole_cannotViewReportActivityLog() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        mvc.perform(get(BASE).with(jwtWithNoRole(noAccess))).andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canViewReportActivityLog() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        mvc.perform(get(BASE).with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))).andExpect(status().isOk());
    }

    @Test
    void financeAdmin_canViewReportActivityLog() throws Exception {
        Employee financeAdmin = freshEmployee("FA");
        mvc.perform(get(BASE).with(jwtWithRole(financeAdmin, "FINANCE_ADMIN"))).andExpect(status().isOk());
    }
}
