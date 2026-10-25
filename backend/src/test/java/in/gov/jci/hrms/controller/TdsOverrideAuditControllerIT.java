package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payroll Workspace TDS tab: HTTP RBAC and reason-length enforcement for the new cancel/audit-history endpoints. Same jwtWithRole() approach as TdsControllerIT/PayrollBatchDisbursalSecurityIT. */
@SpringBootTest
@AutoConfigureMockMvc
class TdsOverrideAuditControllerIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 920_000);
    private static final String BASE = "/api/v1/payroll/tds";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private ObjectMapper objectMapper;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("TDSOA-D" + n, "TDS Override Audit IT Dept " + n));
        desig = designations.save(new Designation("TDSOA Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZTOA" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("TDSOA" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFTDSOA" + n,
                n + "@tdsoa.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private RequestPostProcessor jwtWithNoRole(Employee e) {
        return jwt().jwt(j -> j.subject("tdsoa-" + e.getId()).claim("employee_id", e.getId()));
    }

    private RequestPostProcessor jwtWithRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("tdsoa-" + e.getId()).claim("employee_id", e.getId())
                        .claim("realm_access", Map.of("roles", List.of(roleCode))))
                .authorities(new JwtRoleConverter());
    }

    private String overrideBody(String fy, int month, int year, String reason) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "financialYear", fy, "payrollMonth", month, "payrollYear", year,
                "calculatedAmount", "1000.00", "overriddenAmount", "1200.00",
                "overrideReason", reason, "scope", "MONTH_ONLY"));
    }

    private String cancelBody(String fy, int month, int year, String reason) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "financialYear", fy, "payrollMonth", month, "payrollYear", year, "reason", reason));
    }

    @Test
    void noRole_cannotCancelOrViewAuditHistory() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        Employee subject = freshEmployee("SUBJ1");

        mvc.perform(get(BASE + "/employees/" + subject.getId() + "/override-audit").param("financialYear", "2026-2027").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithNoRole(noAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody("2026-2027", 6, 2026, "A valid cancellation reason")))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canOverrideThenCancel_auditHistoryShowsBothActions() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        Employee subject = freshEmployee("SUBJ2");
        int year = 2960 + (SEQ.incrementAndGet() % 40);
        String fy = year + "-" + (year + 1);

        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody(fy, 6, year, "Valid override reason text")))
                .andExpect(status().isOk());

        mvc.perform(delete(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody(fy, 6, year, "Reverting to the calculated amount")))
                .andExpect(status().isOk());

        mvc.perform(get(BASE + "/employees/" + subject.getId() + "/override-audit").param("financialYear", fy).with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].actionType").value("CANCEL"))
                .andExpect(jsonPath("$[1].actionType").value("CREATE"));
    }

    @Test
    void cancel_withNoExistingOverride_is4xx() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB2");
        Employee subject = freshEmployee("SUBJ3");

        mvc.perform(delete(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody("2026-2027", 6, 2026, "A valid cancellation reason")))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void cancel_reasonShorterThanTenCharsAfterTrim_is4xx() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB3");
        Employee subject = freshEmployee("SUBJ4");
        int year = 2970 + (SEQ.incrementAndGet() % 20);
        String fy = year + "-" + (year + 1);

        mvc.perform(post(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overrideBody(fy, 6, year, "Valid override reason text")))
                .andExpect(status().isOk());

        mvc.perform(delete(BASE + "/employees/" + subject.getId() + "/override").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody(fy, 6, year, "   short   ")))
                .andExpect(status().is4xxClientError());
    }
}
