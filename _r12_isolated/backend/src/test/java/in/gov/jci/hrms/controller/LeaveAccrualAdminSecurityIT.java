package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.LeavePolicyFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accrual administration over HTTP with the real SecurityConfig and DB-backed RBAC: view / retry / run are separate permissions; nobody can supply a balance; employees are shown by code only. */
@SpringBootTest
@AutoConfigureMockMvc
class LeaveAccrualAdminSecurityIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    private final List<Long> grants = new ArrayList<>();
    private Employee user, maker, admin, sysAdmin;

    @BeforeEach void setUp() {
        user = regular("AAU", Gender.MALE); maker = regular("AAM", Gender.FEMALE); admin = regular("AAA", Gender.MALE); sysAdmin = regular("AAS", Gender.FEMALE);
        grant(user, "USER"); grant(maker, "HR_MAKER_PERS"); grant(admin, "HR_ADMIN_PERS"); grant(sysAdmin, "SYSTEM_ADMIN");
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "leave accrual admin IT cleanup"); roleAssignments.save(a); } })));
    }

    private void grant(Employee e, String role) {
        ApplicationUser u = users.save(new ApplicationUser(e, "la-adm-" + role.toLowerCase() + "-" + seq + "-" + e.getId()));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }

    private RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("la-" + e.getId()).claim("employee_id", e.getId())).authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Test void viewRetryAndRunAreSeparatePermissions_noBalanceCanBeTyped_noInternalIdsExposed() throws Exception {
        // a failed initialization (no employment category recorded) is visible to HR by Employee Code and retryable
        Employee failed = new Employee("EMP-LAF-" + seq, "Policy", "LAF", "laf" + seq + "@example.com", java.time.LocalDate.of(2026, 9, 20), dept, designation);
        failed.setCpfAcNo("LAF" + seq); failed.setGender(Gender.MALE); failed.setDateOfBirth(java.time.LocalDate.of(1990, 5, 5)); failed.setPanNumber("ZQFAB" + String.format("%04d", seq % 10000) + "Q");
        failed = employees.save(failed);
        jdbc.update("insert into leave_initialization_requests(employee_id, employee_code, status, last_error) values (?, ?, 'FAILED', 'EMPLOYMENT_CATEGORY_NOT_RECORDED')", failed.getId(), failed.getEmployeeCode());

        mvc.perform(get("/api/leave-accrual/initializations")).andExpect(status().isUnauthorized());
        for (Employee denied : List.of(user, sysAdmin)) {
            mvc.perform(get("/api/leave-accrual/initializations").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(get("/api/leave-accrual/preview").param("dateOfJoining", "2026-09-20").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-accrual/initializations/" + failed.getEmployeeCode() + "/retry").with(as(denied))).andExpect(status().isForbidden());
            mvc.perform(post("/api/leave-accrual/run").with(as(denied)).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"ACCRUAL\",\"date\":\"2027-01-01\"}")).andExpect(status().isForbidden());
        }

        JsonNode rows = json.readTree(mvc.perform(get("/api/leave-accrual/initializations").param("status", "FAILED").with(as(maker))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode mine = null;
        for (JsonNode r : rows) if (r.get("employeeCode").asText().equals(failed.getEmployeeCode())) mine = r;
        assertThat(mine).isNotNull();
        assertThat(mine.get("exception").asText()).isEqualTo("EMPLOYMENT_CATEGORY_NOT_RECORDED");
        assertThat(mine.has("employeeId") || mine.has("id") || mine.has("employee_id")).as("no internal database id").isFalse();
        JsonNode preview = json.readTree(mvc.perform(get("/api/leave-accrual/preview").param("dateOfJoining", "2026-09-20").with(as(maker))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(preview.get("EL|JUL_DEC_2026").decimalValue()).isEqualByComparingTo("7.5");
        assertThat(preview.get("HPL|JUL_DEC_2026").decimalValue()).isEqualByComparingTo("5");

        // the maker can view but neither retry nor run
        mvc.perform(post("/api/leave-accrual/initializations/" + failed.getEmployeeCode() + "/retry").with(as(maker))).andExpect(status().isForbidden());
        mvc.perform(post("/api/leave-accrual/run").with(as(maker)).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"ACCRUAL\",\"date\":\"2027-01-01\"}")).andExpect(status().isForbidden());

        // the admin retries (the policy is re-executed: still FAILED - no category), and cannot run an arbitrary date or an arbitrary kind
        JsonNode retry = json.readTree(mvc.perform(post("/api/leave-accrual/initializations/" + failed.getEmployeeCode() + "/retry").with(as(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(retry.get("status").asText()).isEqualTo("FAILED");
        mvc.perform(post("/api/leave-accrual/run").with(as(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"ACCRUAL\",\"date\":\"2027-03-15\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave-accrual/run").with(as(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"CREDIT_15_EL_TO_EVERYBODY\",\"date\":\"2027-01-01\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave-accrual/run").with(as(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"BUFFER_RECONCILIATION\",\"date\":\"2027-06-30\"}")).andExpect(status().isOk());
        assertThat(count("select count(*) from leave_accrual_audit_events where subject_employee_id = ? and event_type = 'INITIALIZATION_FAILED' and actor_type = 'USER'", failed.getId()))
                .as("the audited actor of an HR retry is the authenticated user").isEqualTo(1);
    }
}
