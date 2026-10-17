package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.RegisteredDeviceRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.FaceTemplateService;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-level RBAC / BOLA of the Attendance Engine with the REAL SecurityConfig and DB-backed RBAC (SEC-002 regression included): a user can only punch, sync, enrol and fetch a cache
 * for THEMSELVES whatever the body / device says; period finalisation / reopen / face revocation exist only through their granted permissions; SYSTEM_ADMIN and SUPER_ADMIN have no
 * implicit business authority. Actors are synthetic employees whose role assignments this test creates and revokes.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AttendanceEngineSecurityIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired RegisteredDeviceRepository devices;
    private final List<Long> grants = new ArrayList<>();
    private Employee user, other, hrAdmin, hrMaker, sysAdmin, superAdmin;

    @BeforeEach void setUp() {
        user = regular("SEA", Gender.MALE); other = regular("SEB", Gender.FEMALE); hrAdmin = regular("SEH", Gender.FEMALE); hrMaker = regular("SEM", Gender.MALE);
        sysAdmin = regular("SES", Gender.MALE); superAdmin = regular("SEX", Gender.FEMALE);
        grant(user, "USER"); grant(other, "USER"); grant(hrAdmin, "HR_ADMIN_PERS"); grant(hrMaker, "HR_MAKER_PERS"); grant(sysAdmin, "SYSTEM_ADMIN");   // SUPER_ADMIN is only a legacy JWT authority: it holds no DB permission either
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "attendance engine security IT cleanup"); roleAssignments.save(a); } })));
    }

    private void grant(Employee e, String role) {
        ApplicationUser u = users.save(new ApplicationUser(e, "ae-sec-" + role.toLowerCase() + "-" + seq + "-" + e.getId()));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }

    private RequestPostProcessor as(Employee e, String... roles) {
        if (e == superAdmin && roles.length == 0) roles = new String[]{"SUPER_ADMIN"};
        return jwt().jwt(j -> j.subject("ae-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(java.util.Arrays.stream(roles).map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, Employee who, String content, String... roles) throws Exception {
        return mvc.perform(b.with(as(who, roles)).contentType(MediaType.APPLICATION_JSON).content(content == null ? "{}" : content));
    }

    private String punchBody(Long employeeId, String device, String uuid) throws Exception {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        if (employeeId != null) m.put("employeeId", employeeId);
        m.put("punchTime", Instant.now().minusSeconds(30).toString()); m.put("punchType", "IN"); m.put("latitude", 28.6139); m.put("longitude", 77.2090); m.put("accuracyMeters", 5);
        if (device != null) m.put("deviceId", device);
        if (uuid != null) m.put("clientUuid", uuid);
        return json.writeValueAsString(m);
    }

    @Test void sec002_aUserCanOnlyPunchForThemselves_viaBodyDeviceOrSync_andEveryRoleIncludingAdminsIsBoundTheSame() throws Exception {
        mvc.perform(post("/api/attendance/punch").contentType(MediaType.APPLICATION_JSON).content(punchBody(null, null, null))).andExpect(status().isUnauthorized());

        // naming another employee: 403 for an ordinary user AND for HR / system / super admins - there is no on-behalf path
        for (Employee actor : List.of(user, hrAdmin, sysAdmin, superAdmin)) {
            send(post("/api/attendance/punch"), actor, punchBody(other.getId(), null, null)).andExpect(status().isForbidden());
        }
        assertThat(count("select count(*) from mobile_punches where employee_id = ?", other.getId())).as("nothing was recorded for the other employee").isZero();

        // a device registered to ANOTHER employee does not make the punch theirs
        RegisteredDevice othersDevice = devices.saveAndFlush(new RegisteredDevice(other, "phone", DeviceType.ANDROID_MOBILE, "sec-dev-" + seq, "android"));
        othersDevice.approve(approver, Instant.now()); devices.saveAndFlush(othersDevice);
        policyBinding("true");
        try {
            send(post("/api/attendance/punch"), user, punchBody(null, othersDevice.getDeviceIdentifier(), null)).andExpect(status().isForbidden());
        } finally { policyBinding("false"); }

        // the principal's own punch is accepted, with the identity taken from the token; an idempotent retry returns the SAME punch
        String key = UUID.randomUUID().toString();
        JsonNode first = json.readTree(send(post("/api/attendance/punch"), user, punchBody(user.getId(), null, key)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        JsonNode retry = json.readTree(send(post("/api/attendance/punch"), user, punchBody(null, null, key)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(first.get("employeeCode").asText()).isEqualTo(user.getEmployeeCode());
        assertThat(retry.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and review_status <> 'REJECTED'", user.getId())).isEqualTo(1);
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and rejection_code = 'DEVICE_NOT_REGISTERED'", user.getId())).as("the refused punch is kept as evidence").isEqualTo(1);

        // the offline batch has no employee field at all and is bound to the token's employee
        String batch = "{\"events\":[{\"clientUuid\":\"" + UUID.randomUUID() + "\",\"punchTime\":\"" + Instant.now().minusSeconds(3600) + "\",\"punchType\":\"OUT\",\"latitude\":28.6,\"longitude\":77.2,\"accuracyMeters\":5}]}";
        send(post("/api/attendance/punch/sync"), other, batch).andExpect(status().isOk());
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and punch_type = 'OUT'", other.getId())).isEqualTo(1);
        assertThat(count("select count(*) from mobile_punches where employee_id = ? and punch_type = 'OUT'", user.getId())).isZero();
    }

    private void policyBinding(String v) { jdbc.update("update attendance_engine_policy set policy_value = ? where policy_key = 'DEVICE_BINDING_REQUIRED'", v); }

    @Test void identityEndpoints_areSelfOnly_revokeNeedsItsPermission_noTemplateInOrdinaryResponses() throws Exception {
        String template = FaceTemplateService.encode(new float[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32});
        String enrol = json.writeValueAsString(Map.of("template", template, "modelId", "model-x"));
        JsonNode enrolled = json.readTree(send(post("/api/attendance/identity/face/enrol"), user, enrol).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(enrolled.get("enrolled").asBoolean()).isTrue();
        assertThat(enrolled.has("template")).isFalse();
        assertThat(count("select count(*) from employee_face_templates where employee_id = ? and status = 'ACTIVE'", user.getId())).isEqualTo(1);
        assertThat(count("select count(*) from employee_face_templates where employee_id = ?", other.getId())).as("enrolment is bound to the token").isZero();
        JsonNode status = json.readTree(mvc.perform(get("/api/attendance/identity/face/status").with(as(user))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(status.toString()).doesNotContain(template);

        // the cache is issued only to the owner's approved device
        RegisteredDevice mine = devices.saveAndFlush(new RegisteredDevice(user, "phone", DeviceType.ANDROID_MOBILE, "sec-cache-" + seq, "android"));
        mine.approve(approver, Instant.now()); devices.saveAndFlush(mine);
        mvc.perform(get("/api/attendance/identity/cache").param("deviceId", mine.getDeviceIdentifier()).with(as(other))).andExpect(status().isForbidden());
        var res = mvc.perform(get("/api/attendance/identity/cache").param("deviceId", mine.getDeviceIdentifier()).with(as(user))).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(res.getHeader("Cache-Control")).contains("no-store");

        // revocation (BIOMETRIC_REVIEW_APPROVE, V237) is restricted to SYSTEM_ADMIN/HR_ADMIN only - HR_ADMIN_PERS's
        // narrower legacy ATTENDANCE_FACE_REVOKE grant was deliberately retired for one consistent biometric-authority policy.
        Employee hrAdminBroad = regular("SEG", Gender.MALE);
        grant(hrAdminBroad, "HR_ADMIN");
        String revoke = json.writeValueAsString(Map.of("employeeCode", user.getEmployeeCode(), "reason", "lost device"));
        for (Employee denied : List.of(user, other, hrMaker, hrAdmin, superAdmin)) send(post("/api/attendance/identity/face/revoke"), denied, revoke).andExpect(status().isForbidden());
        send(post("/api/attendance/identity/face/revoke"), sysAdmin, revoke).andExpect(status().isOk());
        send(post("/api/attendance/identity/face/revoke"), hrAdminBroad, revoke).andExpect(status().isOk());
        assertThat(count("select count(*) from employee_face_templates where employee_id = ? and status = 'ACTIVE'", user.getId())).isZero();
    }

    @Test void periodFinalisationAndReopen_existOnlyThroughTheirPermissions_noImplicitAdminAuthority() throws Exception {
        String base = "/api/attendance/periods/2099/1";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        // employees and the technical admins hold no attendance-period permission
        for (Employee denied : List.of(user, other, sysAdmin, superAdmin)) {
            mvc.perform(get(base).with(as(denied))).andExpect(status().isForbidden());
            send(post(base + "/prepare"), denied, null).andExpect(status().isForbidden());
            send(post(base + "/finalise"), denied, null).andExpect(status().isForbidden());
            send(post(base + "/reopen-requests"), denied, "{\"reason\":\"a perfectly good reason\"}").andExpect(status().isForbidden());
            send(post("/api/attendance/periods/reopen-requests/1/decision"), denied, "{\"approve\":true}").andExpect(status().isForbidden());
        }
        // the maker prepares and requests, but can neither finalise nor decide (checker permissions)
        send(post(base + "/prepare"), hrMaker, null).andExpect(status().isBadRequest());          // authorised - the 2099 period has not ended
        send(post(base + "/finalise"), hrMaker, null).andExpect(status().isForbidden());
        send(post("/api/attendance/periods/reopen-requests/1/decision"), hrMaker, "{\"approve\":true}").andExpect(status().isForbidden());
        // the checker finalises / decides, but does not request
        send(post(base + "/finalise"), hrAdmin, null).andExpect(status().isBadRequest());         // authorised - refused for the business reason PERIOD_NOT_CLOSED
        send(post(base + "/reopen-requests"), hrAdmin, "{\"reason\":\"a perfectly good reason\"}").andExpect(status().isForbidden());
        mvc.perform(get(base).with(as(hrMaker))).andExpect(status().isOk());
    }
}
