package in.gov.jci.hrms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gate 4: HTTP fail-closed admission for seniority register RBAC.
 * DB-backed persisted permissions; JWT claim bypass denial; own-entry only for representations.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SeniorityGovernanceSecurityTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String BASE = "/api/v1/seniority-registers";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private Department dept;
    private Designation designation;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = deptRepo.save(new Department("SNRSEC" + n, "Seniority Sec Dept " + n));
        designation = designationRepo.save(new Designation("Seniority Sec Off " + n));
    }

    // ── Unauthenticated denial ─────────────────────────────────────────────

    @Test
    void unauthenticated_listRegisters_unauthorized() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void unauthenticated_createRegister_unauthorized() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitCode\":\"U1\",\"cadreCode\":\"C1\",\"description\":\"Test\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unauthenticated_addEntry_unauthorized() throws Exception {
        mvc.perform(post(BASE + "/1/entries").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isUnauthorized());
    }

    // ── Wrong-permission denial ────────────────────────────────────────────

    @Test
    void noPermission_forbiddenOnList() throws Exception {
        Employee nobody = freshEmployee();
        mvc.perform(get(BASE).with(asEmployee(nobody)))
                .andExpect(status().isForbidden());
    }

    @Test
    void makerPermission_forbiddenOnPublishProvisional() throws Exception {
        // HR_MAKER_PERS has SENIORITY_PREPARE but not SENIORITY_PUBLISH_PROVISIONAL
        Employee maker = hrUser("HR_MAKER_PERS");
        long regId = createRegisterViaApi(maker);

        mvc.perform(post(BASE + "/" + regId + "/publish-provisional")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(asEmployee(maker)))
                .andExpect(status().isForbidden());
    }

    @Test
    void makerPermission_forbiddenOnFinalApprove() throws Exception {
        Employee maker = hrUser("HR_MAKER_PERS");
        long regId = createRegisterViaApi(maker);

        mvc.perform(post(BASE + "/" + regId + "/final-approve")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(asEmployee(maker)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminPermission_forbiddenOnPrepareEntries() throws Exception {
        // HR_ADMIN has SENIORITY_FINAL_APPROVE but not SENIORITY_PREPARE
        Employee admin = hrUser("HR_ADMIN");
        long regId = createRegisterViaApiAs("HR_MAKER_PERS");

        mvc.perform(post(BASE + "/" + regId + "/entries").contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":1,\"seniorityRank\":1,\"appointmentType\":\"DIRECT_RECRUITMENT\",\"regularAppointmentDate\":\"2020-01-01\",\"selectionOrderReference\":\"SEL-001\"}")
                .with(asEmployee(admin)))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminPers_forbiddenOnFinalApprove() throws Exception {
        // HR_ADMIN_PERS has SENIORITY_DECIDE_REPRESENTATION but NOT SENIORITY_FINAL_APPROVE
        Employee adminPers = hrUser("HR_ADMIN_PERS");
        long regId = createRegisterViaApiAs("HR_MAKER_PERS");

        mvc.perform(post(BASE + "/" + regId + "/final-approve")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(asEmployee(adminPers)))
                .andExpect(status().isForbidden());
    }

    // ── Permitted paths ────────────────────────────────────────────────────

    @Test
    void makerWithPreparePermission_canCreateRegisterAndAddEntries() throws Exception {
        Employee maker = hrUser("HR_MAKER_PERS");
        int n = SEQ.incrementAndGet();

        var created = json.readTree(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitCode\":\"USEC-" + n + "\",\"cadreCode\":\"CSEC-" + n + "\",\"description\":\"Security test unit " + n + "\",\"representationPeriodDays\":30,\"extensionAuthorityRole\":\"HR_ADMIN_PERS\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
    }

    @Test
    void viewerWithViewPermission_canListRegisters() throws Exception {
        Employee viewer = hrUser("AUDITOR");
        mvc.perform(get(BASE).with(asEmployee(viewer)))
                .andExpect(status().isOk());
    }

    // ── Self-approval denial ───────────────────────────────────────────────

    @Test
    void makerAndAdmin_sameActor_cannotFinalApproveOwnRegister() throws Exception {
        // Give one actor both PREPARE and FINAL_APPROVE
        Employee actor = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(actor, "snrsec-" + actor.getId()));
        grantRole(u, "HR_MAKER_PERS");
        grantRole(u, "HR_ADMIN");
        grantRole(u, "HR_ADMIN_PERS");

        int n = SEQ.incrementAndGet();
        // Create as maker (this actor)
        var created = json.readTree(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitCode\":\"USELF-" + n + "\",\"cadreCode\":\"CSELF-" + n + "\",\"description\":\"Self-approval test " + n + "\",\"representationPeriodDays\":30,\"extensionAuthorityRole\":\"HR_ADMIN_PERS\"}")
                .with(asEmployee(actor)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        long regId = created.get("id").asLong();

        // Add entry and publish provisional first
        Employee emp = freshEmployee();
        mvc.perform(post(BASE + "/" + regId + "/entries").contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":" + emp.getId() + ",\"seniorityRank\":1,\"appointmentType\":\"DIRECT_RECRUITMENT\",\"regularAppointmentDate\":\"2020-01-01\",\"selectionOrderReference\":\"SEL-SELF-001\"}")
                .with(asEmployee(actor)))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + regId + "/publish-provisional")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(asEmployee(actor)))
                .andExpect(status().isOk());

        // Same actor tries to final approve → 422 (self-approval block)
        mvc.perform(post(BASE + "/" + regId + "/final-approve")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(asEmployee(actor)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── JWT bypass denial ─────────────────────────────────────────────────

    @Test
    void jwtClaimAlone_withoutDbRole_forbidden() throws Exception {
        Employee emp = freshEmployee();
        // No ApplicationUser row, no DB role assignment

        mvc.perform(get(BASE)
                .with(jwt().jwt(j -> j.subject("snrsec-" + emp.getId())
                        .claim("employee_id", emp.getId()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
                                new SimpleGrantedAuthority("ROLE_HR_ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void jwtWithWrongDbRole_forbiddenOnCreate() throws Exception {
        Employee emp = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(emp, "snrsec-" + emp.getId()));
        // HR_ADMIN has only SENIORITY_FINAL_APPROVE, not SENIORITY_PREPARE
        grantRole(u, "HR_ADMIN");

        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitCode\":\"UJWT\",\"cadreCode\":\"CJWT\",\"description\":\"JWT test\",\"representationPeriodDays\":30}")
                .with(asEmployee(emp)))
                .andExpect(status().isForbidden());
    }

    // ── Audit timeline ─────────────────────────────────────────────────────

    @Test
    void auditTimeline_hasActionActorRoleAndTimestamp() throws Exception {
        Employee maker = hrUser("HR_MAKER_PERS");
        long regId = createRegisterViaApi(maker);

        JsonNode timeline = json.readTree(mvc.perform(get(BASE + "/" + regId + "/audit")
                .with(asEmployee(maker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(timeline.isArray()).isTrue();
        assertThat(timeline.size()).isGreaterThanOrEqualTo(1);
        JsonNode entry = timeline.get(0);
        assertThat(entry.get("action").asText()).isNotBlank();
        assertThat(entry.get("actor").asText()).isNotBlank();
        assertThat(entry.get("actorRole").asText()).isNotBlank();
        assertThat(entry.get("occurredAt").asText()).isNotBlank();
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("SNRSEC-E" + n, "SNRFirst", "SNRLast" + n,
                n + "@snrsec.test", LocalDate.of(2000, 1, 1), dept, designation);
        e.setCpfAcNo(String.format("S%09d", n % 1000000000));
        e.setPanNumber(String.format("SNRSX%04dZ", n % 10000));
        return employeeRepo.save(e);
    }

    private Employee hrUser(String role) {
        Employee e = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "snrsec-" + e.getId()));
        grantRole(u, role);
        return e;
    }

    private void grantRole(ApplicationUser u, String role) {
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                u.getId(), role, "ALL_JCI", null);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asEmployee(Employee e) {
        return jwt().jwt(j -> j.subject("snrsec-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private long createRegisterViaApi(Employee maker) throws Exception {
        int n = SEQ.incrementAndGet();
        var resp = json.readTree(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"unitCode\":\"USECAPI-" + n + "\",\"cadreCode\":\"CSECAPI-" + n + "\",\"description\":\"API test unit " + n + "\",\"representationPeriodDays\":30,\"extensionAuthorityRole\":\"HR_ADMIN_PERS\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        return resp.get("id").asLong();
    }

    private long createRegisterViaApiAs(String role) throws Exception {
        Employee actor = hrUser(role);
        return createRegisterViaApi(actor);
    }
}
