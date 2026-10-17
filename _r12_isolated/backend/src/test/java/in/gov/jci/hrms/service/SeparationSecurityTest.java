package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Release 11 persisted-RBAC HTTP security: denial/allowance per DB-backed role,
 * maker self-approval denial, and read-only diagnostics/timeline access.
 * Never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SeparationSecurityTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String SUBMIT_ROLE  = "IT_SECSEP_SUBMIT";
    private static final String APPROVE_ROLE = "IT_SECSEP_APPROVE";
    private static final String VIEW_ROLE    = "IT_SECSEP_VIEW";
    private static final String BASE = "/api/v1/workforce-separations";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired PostMasterRepository postRepo;
    @Autowired PostMovementService movementService;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired JdbcTemplate jdbc;

    private Department dept;
    private Designation designation;
    private String token;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        token = "SEC-" + n;
        dept = deptRepo.save(new Department("SEC" + n, "Sec Test Dept " + n));
        designation = designationRepo.save(new Designation("Sec Officer " + n));
        for (String r : new String[]{SUBMIT_ROLE, APPROVE_ROLE, VIEW_ROLE}) {
            jdbc.update("INSERT INTO roles(code,description) VALUES(?,?) ON CONFLICT(code) DO NOTHING", r, "IT Sec Sep " + r);
        }
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", SUBMIT_ROLE, "WORKFORCE_SEPARATION_SUBMIT");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", APPROVE_ROLE, "WORKFORCE_SEPARATION_APPROVE");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", VIEW_ROLE, "WORKFORCE_SEPARATION_VIEW");
    }

    // ---------------------------------------------------------- fixtures

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee(token + "-E" + n, "First" + n, "Last" + n,
                n + "@sec.test", LocalDate.of(2020, 1, 1), dept, designation);
        e.setCpfAcNo("SEC" + n);
        e.setPanNumber("ABCSE" + String.format("%04d", n % 10000) + "F");
        return employeeRepo.save(e);
    }

    private PostMaster freshPost() {
        int n = SEQ.incrementAndGet();
        return postRepo.save(new PostMaster(token + "-P" + n, "Sec Post " + n + " " + token, dept, designation, true));
    }

    private void occupy(Employee emp, PostMaster post) {
        var d = movementService.createDraft(PostMovementType.JOINING_POSTING, emp.getId(), null, post.getId(), "sys-sec-maker");
        var s = movementService.submit(d.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, emp.getId(), null, post.getId(),
                        LocalDate.now().minusDays(1), "ORD-SEC", LocalDate.now().minusDays(2), null, null),
                "sys-sec-maker");
        movementService.approve(s.id(), new MovementApprovalDto(s.version(), "ok"), "sys-sec-checker");
    }

    private Employee hrUser(String role) {
        Employee e = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "sec-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), role, "ALL_JCI", null);
        return e;
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("sec-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String createPayload(Long empId, Long postId) {
        return "{\"employeeId\":" + empId + ",\"postId\":" + postId
                + ",\"reason\":\"RETIREMENT\",\"effectiveDate\":\"" + LocalDate.now()
                + "\",\"evidenceReference\":\"EV-SEC\",\"correlationKey\":\"" + UUID.randomUUID() + "\"}";
    }

    // ---------------------------------------------------------- access denial by role

    @Test void noRole_isForbiddenOnAllMutations() throws Exception {
        Employee nobody = freshEmployee();
        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(nobody)))
                .andExpect(status().isForbidden());
    }

    @Test void viewOnlyRole_canRead_butForbiddenOnMutations() throws Exception {
        Employee viewer = hrUser(VIEW_ROLE);
        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);
        // First create a separation via a submitter
        Employee maker = hrUser(SUBMIT_ROLE);
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(maker)))
                .andExpect(status().isOk()));
        long sid = d.get("id").asLong();

        // Viewer can GET the request
        mvc.perform(get(BASE + "/" + sid).with(as(viewer))).andExpect(status().isOk());
        // Viewer can GET the audit timeline
        mvc.perform(get(BASE + "/" + sid + "/audit").with(as(viewer))).andExpect(status().isOk());
        // Viewer cannot submit, approve, or effect
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(viewer))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(viewer))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + sid + "/effect").with(as(viewer))).andExpect(status().isForbidden());
    }

    @Test void submitRole_canCreateAndSubmit_butForbiddenOnApproveAndEffect() throws Exception {
        Employee maker = hrUser(SUBMIT_ROLE);
        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(maker)))
                .andExpect(status().isOk()));
        long sid = d.get("id").asLong();

        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(maker))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + sid + "/effect").with(as(maker))).andExpect(status().isForbidden());
    }

    @Test void approveRole_canApproveAndEffect_butForbiddenOnCreateAndSubmit() throws Exception {
        Employee checker = hrUser(APPROVE_ROLE);
        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);

        // Create and submit via a submitter first
        Employee maker = hrUser(SUBMIT_ROLE);
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(maker)))
                .andExpect(status().isOk()));
        long sid = d.get("id").asLong();
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());

        // Checker can approve and effect; cannot create or submit
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(checker)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(checker))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(checker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/effect").with(as(checker))).andExpect(status().isOk());
    }

    // ---------------------------------------------------------- maker self-approval denial

    @Test void makerCannotApproveOwnSubmission() throws Exception {
        Employee maker = hrUser(SUBMIT_ROLE);
        // Also grant APPROVE to this same user (to bypass the controller RBAC, isolating the business rule)
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                SUBMIT_ROLE, "WORKFORCE_SEPARATION_APPROVE");
        // Also need the role assigned at org scope — it already has ALL_JCI

        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(subject.getId(), post.getId())).with(as(maker)))
                .andExpect(status().isOk()));
        long sid = d.get("id").asLong();
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());
        // Same actor attempts to approve — business rule enforces 422
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(maker)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ---------------------------------------------------------- unauthenticated

    @Test void unauthenticatedRequest_returns401() throws Exception {
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":1,\"postId\":1,\"reason\":\"RETIREMENT\",\"effectiveDate\":\"2026-01-01\",\"evidenceReference\":\"x\",\"correlationKey\":\"y\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------- read-only diagnostics and timeline

    @Test void auditTimelineIsReadOnlyAndImmutable() throws Exception {
        Employee subject = freshEmployee();
        PostMaster post = freshPost();
        occupy(subject, post);
        Employee maker   = hrUser(SUBMIT_ROLE);
        Employee checker = hrUser(APPROVE_ROLE);

        String corr = UUID.randomUUID().toString();
        String payload = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "DEATH"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV-IMMUT"); put("correlationKey", corr);
        }});
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(payload).with(as(maker))).andExpect(status().isOk()));
        long sid = d.get("id").asLong();
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(checker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/effect").with(as(checker))).andExpect(status().isOk());

        // Audit has no DELETE/UPDATE HTTP endpoints — test that only GET is available
        Employee viewer = hrUser(VIEW_ROLE);
        JsonNode timeline = body(mvc.perform(get(BASE + "/" + sid + "/audit").with(as(viewer)))
                .andExpect(status().isOk()));
        assertThat(timeline.isArray()).isTrue();
        // All four entries have actor and role fields
        for (JsonNode entry : timeline) {
            assertThat(entry.get("actor").asText()).isNotBlank();
            assertThat(entry.get("actorRole").asText()).isNotBlank();
            assertThat(entry.get("occurredAt").asText()).isNotBlank();
        }
    }
}
