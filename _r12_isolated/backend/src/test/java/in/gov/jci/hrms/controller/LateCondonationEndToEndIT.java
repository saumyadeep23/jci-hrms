package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.LateCondonationFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-level runtime verification of the whole monthly governance chain with the REAL SecurityConfig, DB-backed RBAC and services:
 * HR Maker -> HR Admin -> authority (HoD / Regional Manager) -> HR Admin posting -> ledger reversal -> register. Actors are throw-away fixture employees whose role
 * assignments this test creates and revokes itself; no real user (employee 2801 included) is touched.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LateCondonationEndToEndIT extends LateCondonationFixture {
    private static final String BASE = "/api/v1/attendance/late-condonation";

    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    final List<Long> grants = new ArrayList<>(); Employee sysAdmin; Long pHod, pHodRetained, pRm;

    @BeforeEach void setUp() {
        buildFixture();
        sysAdmin = emp("LCS", headOffice);
        grant(maker, "HR_MAKER_PERS"); grant(admin, "HR_ADMIN_PERS"); grant(sysAdmin, "SYSTEM_ADMIN");
        balance(hoEmp1, year); balance(fieldEmp, year);
        pHod = penalty(hoEmp1, day(2)); pHodRetained = penalty(hoEmp1, day(5)); pRm = penalty(fieldEmp, day(3));
    }
    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "E2E fixture cleanup"); roleAssignments.save(a); } })));
        removeAssignments();
    }
    private void grant(Employee e, String role) {
        ApplicationUser u = users.save(new ApplicationUser(e, "lc-e2e-" + role.toLowerCase() + "-" + seq));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }
    private RequestPostProcessor as(Employee e, String... roles) {
        return jwt().jwt(j -> j.subject("lc-" + e.getId()).claim("employee_id", e.getId())).authorities(java.util.Arrays.stream(roles).map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }
    private JsonNode body(ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString()); }
    private ResultActions post(Employee who, String path, String content, String... roles) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE + path).with(as(who, roles)).contentType(MediaType.APPLICATION_JSON).content(content));
    }
    private boolean has(JsonNode cycle, String action) { for (JsonNode a : cycle.get("actions")) if (a.asText().equals(action)) return true; return false; }

    @Test void monthlyChain_makerToAdminToAuthorityToPostingToRegister_withRealRbac() throws Exception {
        // ---- HR Maker opens and prepares; forbidden actions are refused --------------------------------------------------------
        JsonNode cycle = body(post(maker, "/cycles", "{\"year\":" + year + ",\"month\":" + month + "}").andExpect(status().isCreated()));
        long id = cycle.get("id").asLong();
        assertThat(cycle.get("periodLabel").asText()).isEqualTo(in.gov.jci.hrms.service.LateCondonationReportService.periodLabel(periodStart, periodEnd));
        assertThat(cycle.get("status").asText()).isEqualTo("OPEN"); assertThat(cycle.get("cases").asInt()).isEqualTo(3);
        assertThat(has(cycle, "PREPARE")).isTrue(); assertThat(has(cycle, "SUBMIT")).isTrue(); assertThat(has(cycle, "FORWARD")).isFalse(); assertThat(has(cycle, "POST")).isFalse();
        JsonNode records = body(mvc.perform(get(BASE + "/cycles/" + id + "/records").with(as(maker))).andExpect(status().isOk()));
        assertThat(records).hasSize(3);
        long firstCase = records.get(0).get("recordId").asLong();
        mvc.perform(patch(BASE + "/records/" + firstCase + "/preparation").with(as(maker)).contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Device offline that morning\",\"flagged\":false}")).andExpect(status().isOk());
        for (String forbidden : List.of("/cycles/" + id + "/accept", "/cycles/" + id + "/forward", "/cycles/" + id + "/compile", "/cycles/" + id + "/post", "/cycles/" + id + "/close", "/cycles/" + id + "/register"))
            mvc.perform(forbidden.endsWith("register") ? get(BASE + forbidden).with(as(maker)) : org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE + forbidden).with(as(maker))).andExpect(status().isForbidden());
        post(maker, "/authority/decisions", "{\"recordIds\":[" + firstCase + "],\"decision\":\"APPROVE\"}").andExpect(status().isForbidden());   // not the assigned authority (and no cases are forwarded yet)
        // ---- SYSTEM_ADMIN / SUPER_ADMIN: nothing implicit ---------------------------------------------------------------------
        mvc.perform(get(BASE + "/cycles").with(as(sysAdmin, "SYSTEM_ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/cycles").with(as(sysAdmin, "SUPER_ADMIN", "HR_ADMIN"))).andExpect(status().isForbidden());
        post(sysAdmin, "/cycles/" + id + "/forward", "", "SUPER_ADMIN", "SYSTEM_ADMIN").andExpect(status().isForbidden());
        // ---- submit, HR Admin scrutiny: return then accept ---------------------------------------------------------------------
        cycle = body(post(maker, "/cycles/" + id + "/submit", "").andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("SUBMITTED_TO_HR_ADMIN"); assertThat(has(cycle, "PREPARE")).isFalse();
        post(maker, "/cycles/" + id + "/return", "{\"reason\":\"self review attempt\"}").andExpect(status().isForbidden());
        post(admin, "/cycles/" + id + "/return", "{\"reason\":\"\"}").andExpect(status().isBadRequest());
        cycle = body(post(admin, "/cycles/" + id + "/return", "{\"reason\":\"Attach the device log for the flagged morning\"}").andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("RETURNED_TO_MAKER"); assertThat(cycle.get("returnReason").asText()).contains("device log");
        post(maker, "/cycles/" + id + "/submit", "").andExpect(status().isOk());
        cycle = body(mvc.perform(get(BASE + "/cycles/" + id).with(as(admin))).andExpect(status().isOk()));
        assertThat(has(cycle, "ACCEPT")).isTrue(); assertThat(has(cycle, "RETURN")).isTrue(); assertThat(has(cycle, "POST")).isFalse();
        post(admin, "/cycles/" + id + "/accept", "").andExpect(status().isOk());
        JsonNode preview = body(mvc.perform(get(BASE + "/cycles/" + id + "/routing-preview").with(as(admin))).andExpect(status().isOk()));
        assertThat(preview).hasSize(3); preview.forEach(p -> assertThat(p.get("error").isNull()).isTrue());
        cycle = body(post(admin, "/cycles/" + id + "/forward", "").andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("FORWARDED_TO_AUTHORITIES");
        // ---- authorities: only their own batch, no role required ------------------------------------------------------------------
        JsonNode hodBatches = body(mvc.perform(get(BASE + "/authority/batches").with(as(hod))).andExpect(status().isOk()));
        JsonNode rmBatches = body(mvc.perform(get(BASE + "/authority/batches").with(as(rm))).andExpect(status().isOk()));
        assertThat(hodBatches).hasSize(1); assertThat(rmBatches).hasSize(1); assertThat(hodBatches.get(0).get("total").asInt()).isEqualTo(2); assertThat(rmBatches.get(0).get("total").asInt()).isEqualTo(1);
        mvc.perform(get(BASE + "/authority/batches").with(as(outsider))).andExpect(status().isOk());
        assertThat(body(mvc.perform(get(BASE + "/authority/batches").with(as(outsider))))).isEmpty();
        long hodBatchId = hodBatches.get(0).get("batchId").asLong(), rmBatchId = rmBatches.get(0).get("batchId").asLong();
        mvc.perform(get(BASE + "/authority/batches/" + hodBatchId).with(as(rm))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/authority/batches/" + hodBatchId).with(as(admin, "HR_ADMIN", "SUPER_ADMIN"))).andExpect(status().isForbidden());   // HR is not the authority
        JsonNode detail = body(mvc.perform(get(BASE + "/authority/batches/" + hodBatchId).with(as(hod))).andExpect(status().isOk()));
        assertThat(detail.get("employees")).hasSize(1); JsonNode cases = detail.get("employees").get(0).get("cases");
        JsonNode history = body(mvc.perform(get(BASE + "/authority/batches/" + hodBatchId + "/history/" + detail.get("employees").get(0).get("employeeCode").asText()).with(as(hod))).andExpect(status().isOk()));
        assertThat(history).isNotEmpty();
        mvc.perform(get(BASE + "/authority/batches/" + hodBatchId + "/history/" + fieldEmp.getEmployeeCode()).with(as(hod))).andExpect(status().isForbidden());
        long approveId = 0, retainId = 0;
        for (JsonNode c : cases) { if (c.get("attendanceDate").asText().equals(day(2).toString())) approveId = c.get("recordId").asLong(); else retainId = c.get("recordId").asLong(); }
        post(hod, "/authority/decisions", "{\"recordIds\":[" + retainId + "],\"decision\":\"RETAIN\",\"remarks\":\"\"}").andExpect(status().isBadRequest());
        post(rm, "/authority/decisions", "{\"recordIds\":[" + approveId + "],\"decision\":\"APPROVE\"}").andExpect(status().isForbidden());     // another authority's case
        post(hoEmp1, "/authority/decisions", "{\"recordIds\":[" + approveId + "],\"decision\":\"APPROVE\"}").andExpect(status().isForbidden());  // the employee themself
        assertThat(body(post(hod, "/authority/decisions", "{\"recordIds\":[" + approveId + "],\"decision\":\"APPROVE\",\"remarks\":\"Verified\"}").andExpect(status().isOk())).get("cycleStatus").asText()).isEqualTo("PARTIALLY_DECIDED");
        post(hod, "/authority/decisions", "{\"recordIds\":[" + retainId + "],\"decision\":\"RETAIN\",\"remarks\":\"Repeated late arrival\"}").andExpect(status().isOk());
        cycle = body(mvc.perform(get(BASE + "/cycles/" + id).with(as(admin))).andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("PARTIALLY_DECIDED"); assertThat(has(cycle, "COMPILE")).isFalse(); assertThat(has(cycle, "POST")).isFalse();
        JsonNode partial = body(mvc.perform(get(BASE + "/cycles/" + id + "/summary").with(as(admin))).andExpect(status().isOk()));
        assertThat(partial.get("authorityBatchesPending").asInt()).isEqualTo(1); assertThat(partial.get("pendingDecision").asInt()).isEqualTo(1); assertThat(partial.get("payrollBlockingPolicyIntroduced").asBoolean()).isFalse();
        post(admin, "/cycles/" + id + "/post", "").andExpect(status().isBadRequest());                                                   // cannot post while decisions are outstanding
        post(rm, "/authority/decisions", "{\"recordIds\":[" + body(mvc.perform(get(BASE + "/authority/batches/" + rmBatchId).with(as(rm)))).get("employees").get(0).get("cases").get(0).get("recordId").asLong() + "],\"decision\":\"APPROVE\"}").andExpect(status().isOk());
        // ---- HR Admin: compile, post (idempotent), close ---------------------------------------------------------------------------
        cycle = body(mvc.perform(get(BASE + "/cycles/" + id).with(as(admin))).andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("DECISION_COMPLETE"); assertThat(has(cycle, "COMPILE")).isTrue(); assertThat(has(cycle, "POST")).isFalse();
        post(maker, "/cycles/" + id + "/compile", "").andExpect(status().isForbidden());
        post(admin, "/cycles/" + id + "/compile", "").andExpect(status().isOk());
        post(maker, "/cycles/" + id + "/post", "").andExpect(status().isForbidden());
        JsonNode posted = body(post(admin, "/cycles/" + id + "/post", "").andExpect(status().isOk()));
        assertThat(posted.get("posted").asInt()).isEqualTo(2); assertThat(posted.get("alreadyPosted").asBoolean()).isFalse();
        assertThat(body(post(admin, "/cycles/" + id + "/post", "").andExpect(status().isOk())).get("alreadyPosted").asBoolean()).isTrue();
        assertThat(count("select count(*) from leave_ledger_entries where reversal_of_entry_id in (?,?,?)", pHod, pHodRetained, pRm)).isEqualTo(2);
        assertThat(count("select count(*) from leave_ledger_entries where reversal_of_entry_id = ?", pHodRetained)).isZero();
        assertThat(balances.findByEmployeeIdAndLeaveTypeIdAndYear(hoEmp1.getId(), cl.getId(), year).orElseThrow().getUsedDays()).isEqualByComparingTo(new BigDecimal("0.5"));
        post(maker, "/cycles/" + id + "/close", "").andExpect(status().isForbidden());
        cycle = body(post(admin, "/cycles/" + id + "/close", "").andExpect(status().isOk()));
        assertThat(cycle.get("status").asText()).isEqualTo("CLOSED");
        // ---- register + export + employee view ------------------------------------------------------------------------------------
        JsonNode reg = body(mvc.perform(get(BASE + "/cycles/" + id + "/register").with(as(admin))).andExpect(status().isOk()));
        assertThat(reg.get("organisation").asText()).isEqualTo("The Jute Corporation of India Limited"); assertThat(reg.get("rows")).hasSize(3);
        assertThat(reg.get("summary").get("posted").asInt()).isEqualTo(2); assertThat(reg.get("summary").get("restoredDays").decimalValue()).isEqualByComparingTo("1.0");
        byte[] xlsx = mvc.perform(get(BASE + "/cycles/" + id + "/register/export").param("format", "xlsx").with(as(admin))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(xlsx, 0, 2)).isEqualTo("PK");
        mvc.perform(get(BASE + "/cycles/" + id + "/register/export").param("format", "pdf").with(as(maker))).andExpect(status().isForbidden());
        JsonNode mine = body(mvc.perform(get("/api/v1/attendance/late-penalties/mine").param("from", periodStart.toString()).param("to", periodEnd.toString()).with(as(hoEmp1))).andExpect(status().isOk()));
        assertThat(mine).hasSize(2); assertThat(mine.findValuesAsText("monthlyStatus")).containsExactlyInAnyOrder("CONDONATION_POSTED", "PENALTY_RETAINED");
        assertThat(count("select count(*) from late_condonation_events where cycle_id = ?", id)).isGreaterThan(15);
        assertThat(count("select count(*) from user_role_assignments where revoked_at is null and role_code in ('SYSTEM_ADMIN') and user_id in (select id from application_users where employee_id = ?)", sysAdmin.getId())).isEqualTo(1);
        assertThat(count("select count(*) from role_permissions where role_code in ('SYSTEM_ADMIN') and permission_code like 'LATE_CONDONATION_%'")).isZero();
    }

    @Test void anonymousIsRejected() throws Exception {
        mvc.perform(get(BASE + "/cycles")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/authority/batches")).andExpect(status().isUnauthorized());
    }
}
