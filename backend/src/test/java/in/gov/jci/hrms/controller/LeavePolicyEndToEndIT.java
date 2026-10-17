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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-level RBAC / BOLA verification of the leave-policy endpoints with the REAL SecurityConfig and DB-backed RBAC: an employee sees only their own eligibility and
 * applications, HR acts only through the permission it is granted (Personnel clearance, evidence verification), and SYSTEM_ADMIN has no leave-business authority.
 * Actors are synthetic fixture employees whose role assignments this test creates and revokes.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LeavePolicyEndToEndIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    private final List<Long> grants = new ArrayList<>();
    private Employee applicant, other, hr, maker, sysAdmin;

    @BeforeEach void setUp() {
        applicant = regular("EEA", Gender.MALE); other = regular("EEB", Gender.MALE); hr = regular("EEH", Gender.FEMALE); maker = regular("EEM", Gender.FEMALE); sysAdmin = regular("EES", Gender.MALE);
        grant(applicant, "USER"); grant(other, "USER"); grant(hr, "HR_ADMIN_PERS"); grant(maker, "HR_MAKER_PERS"); grant(sysAdmin, "SYSTEM_ADMIN");
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "leave policy E2E cleanup"); roleAssignments.save(a); } })));
    }

    private void grant(Employee e, String role) {
        ApplicationUser u = users.save(new ApplicationUser(e, "lp-e2e-" + role.toLowerCase() + "-" + seq + "-" + e.getId()));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }

    private RequestPostProcessor as(Employee e, String... roles) {
        return jwt().jwt(j -> j.subject("lp-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(java.util.Arrays.stream(roles).map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, Employee who, String content) throws Exception {
        return mvc.perform(b.with(as(who)).contentType(MediaType.APPLICATION_JSON).content(content == null ? "{}" : content));
    }

    private JsonNode body(ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString()); }

    private long createPaternity(Employee who) throws Exception {
        LocalDate d = BASE.plusDays(30);
        String req = json.writeValueAsString(java.util.Map.of("employeeId", who.getId(), "leaveTypeId", type("PATERNITY").getId(), "startDate", d.toString(), "endDate", d.plusDays(4).toString(),
                "totalDays", 5, "reason", "birth of child", "categoryDetails", java.util.Map.of("deliveryDate", d.toString())));
        JsonNode created = body(send(post("/api/leave-applications"), who, req).andExpect(status().isCreated()));
        return created.get("id").asLong();
    }

    @Test void policyApplicationLifecycleOverHttp_selfOnly_bolaSafe_noSystemAdminAuthority() throws Exception {
        // anonymous
        mvc.perform(get("/api/leave-applications/policy/eligibility")).andExpect(status().isUnauthorized());

        // the applicant's own eligibility (never a client-supplied employee id) and application, with the policy consequence returned
        JsonNode eligibility = body(mvc.perform(get("/api/leave-applications/policy/eligibility").with(as(applicant))).andExpect(status().isOk()));
        boolean paternityApplicable = false; for (JsonNode c : eligibility) if (c.get("code").asText().equals("PATERNITY")) paternityApplicable = c.get("applicable").asBoolean();
        assertThat(paternityApplicable).isTrue();
        long id = createPaternity(applicant);
        JsonNode app = body(mvc.perform(get("/api/leave-applications/" + id).with(as(applicant))).andExpect(status().isOk()));
        assertThat(app.get("accountingMode").asText()).isEqualTo("NON_DEBIT"); assertThat(app.get("payConsequence").asText()).isEqualTo("PAID");

        // BOLA: another employee cannot read, attach evidence to, resume or preview for the applicant
        mvc.perform(get("/api/leave-applications/" + id).with(as(other))).andExpect(status().isForbidden());
        send(post("/api/leave-applications/" + id + "/evidence"), other, "{\"evidenceType\":\"BIRTH_CERTIFICATE\",\"documentId\":" + document(other) + "}").andExpect(status().isForbidden());
        send(post("/api/leave-applications/" + id + "/resumption"), other, "{\"actualResumptionDate\":\"" + BASE.plusDays(60) + "\"}").andExpect(status().isForbidden());
        String preview = json.writeValueAsString(java.util.Map.of("employeeId", applicant.getId(), "leaveTypeId", type("PATERNITY").getId(), "startDate", BASE.toString(), "endDate", BASE.plusDays(3).toString()));
        send(post("/api/leave-applications/preview"), other, preview).andExpect(status().isForbidden());
        send(post("/api/leave-applications/preview"), applicant, preview).andExpect(status().isOk());

        // the applicant attaches the certificate; verification is HR's act - not the applicant's, not another employee's, not SYSTEM_ADMIN's
        JsonNode ev = body(send(post("/api/leave-applications/" + id + "/evidence"), applicant, "{\"evidenceType\":\"BIRTH_CERTIFICATE\",\"documentId\":" + document(applicant) + "}").andExpect(status().isOk()));
        String verify = "/api/leave-applications/" + id + "/evidence/" + ev.get("id").asLong() + "/verification";
        send(post(verify), applicant, "{\"approved\":true}").andExpect(status().isForbidden());
        send(post(verify), other, "{\"approved\":true}").andExpect(status().isForbidden());
        send(post(verify), sysAdmin, "{\"approved\":true}").andExpect(status().isForbidden());
        send(post(verify), maker, "{\"approved\":true,\"remarks\":\"original seen\"}").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select ab.employee_code from leave_application_actions a join employees ab on ab.id = a.action_by where a.application_id=? and a.action_type='EVIDENCE_VERIFIED'", String.class, id))
                .as("the audit actor is the authenticated HR user").isEqualTo(maker.getEmployeeCode());
        JsonNode evidence = body(mvc.perform(get("/api/leave-applications/" + id + "/evidence").with(as(applicant))).andExpect(status().isOk()));
        assertThat(evidence.get("attached").get(0).get("verificationStatus").asText()).isEqualTo("VERIFIED");
        mvc.perform(get("/api/leave-applications/" + id + "/evidence").with(as(other))).andExpect(status().isForbidden());
    }

    @Test void personnelClearance_isGrantedOnlyThroughItsPermission_hrAdminPersYes_everyoneElseNo() throws Exception {
        LocalDate d = BASE.plusDays(10);
        java.util.Map<String, Object> abroad = new java.util.LinkedHashMap<>(java.util.Map.of("ground", "OTHER_PURPOSES", "abroadVisit", true, "destinationCountry", "Nepal", "noCorporationExpenditure", true,
                "noForeignFinancialHelp", true, "noForeignHospitalityFcra", true, "undertakingNoForeignAssignment", true, "undertakingReturnOnExpiry", true));
        String req = json.writeValueAsString(java.util.Map.of("employeeId", applicant.getId(), "leaveTypeId", type("SCL").getId(), "startDate", d.toString(), "endDate", d.plusDays(4).toString(),
                "totalDays", 5, "reason", "private visit", "categoryDetails", abroad));
        long id = body(send(post("/api/leave-applications"), applicant, req).andExpect(status().isCreated())).get("id").asLong();
        send(post("/api/leave-applications/" + id + "/submit"), applicant, null).andExpect(status().isOk());
        String clear = "/api/leave-applications/" + id + "/personnel-clearance";
        String bodyJson = "{\"remarks\":\"No vigilance case pending\"}";
        send(post(clear), applicant, bodyJson).andExpect(status().isForbidden());
        send(post(clear), other, bodyJson).andExpect(status().isForbidden());
        send(post(clear), maker, bodyJson).andExpect(status().isForbidden());               // HR maker may verify documents, not clear the application
        send(post(clear), sysAdmin, bodyJson).andExpect(status().isForbidden());            // no SYSTEM_ADMIN business authority
        JsonNode cleared = body(send(post(clear), hr, bodyJson).andExpect(status().isOk()));
        assertThat(cleared.get("personnelCleared").asBoolean()).isTrue(); assertThat(cleared.get("abroadVisit").asBoolean()).isTrue();
        send(post(clear), hr, bodyJson).andExpect(status().isBadRequest());                 // recorded once
    }
}
