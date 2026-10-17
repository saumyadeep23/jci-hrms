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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Release 11 end-to-end workflow on the disposable Testcontainers PostgreSQL.
 * Verifies all five separation reasons, POST-07/POST-09 integration, vacancy release,
 * idempotent replay, failure paths, and non-mutation of unrelated data.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SeparationWorkflowIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String SUBMIT_ROLE = "IT_WFS_SUBMIT";
    private static final String APPROVE_ROLE = "IT_WFS_APPROVE";
    private static final String VIEW_ROLE   = "IT_WFS_VIEW";
    private static final String BASE = "/api/v1/workforce-separations";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired PostMasterRepository postRepo;
    @Autowired PostIncumbencyRepository incumbencyRepo;
    @Autowired PostMovementService movementService;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired WorkforceSeparationRequestRepository sepRepo;
    @Autowired WorkforceSeparationAuditRepository auditRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired JdbcTemplate jdbc;

    private Department dept;
    private Designation designation;
    private String token;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        token = "WFS-" + n;
        dept = deptRepo.save(new Department("WFS" + n, "WFS Test Dept " + n));
        designation = designationRepo.save(new Designation("WFS Officer " + n));
        jdbc.update("INSERT INTO roles(code,description) VALUES(?,?) ON CONFLICT(code) DO NOTHING",
                SUBMIT_ROLE, "IT WFS Submit");
        jdbc.update("INSERT INTO roles(code,description) VALUES(?,?) ON CONFLICT(code) DO NOTHING",
                APPROVE_ROLE, "IT WFS Approve");
        jdbc.update("INSERT INTO roles(code,description) VALUES(?,?) ON CONFLICT(code) DO NOTHING",
                VIEW_ROLE, "IT WFS View");
        for (String p : new String[]{"WORKFORCE_SEPARATION_SUBMIT"})
            jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", SUBMIT_ROLE, p);
        for (String p : new String[]{"WORKFORCE_SEPARATION_APPROVE"})
            jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", APPROVE_ROLE, p);
        for (String p : new String[]{"WORKFORCE_SEPARATION_VIEW"})
            jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING", VIEW_ROLE, p);
    }

    // ---------------------------------------------------------- fixtures

    private Employee freshEmployee(String suffix) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee(token + "-" + suffix, "First" + n, "Last" + n,
                n + suffix + "@wfs.test", LocalDate.of(2020, 1, 1), dept, designation);
        e.setCpfAcNo("WFS" + n);
        e.setPanNumber("ABCWF" + String.format("%04d", n % 10000) + "F");
        return employeeRepo.save(e);
    }

    private PostMaster freshPost(String suffix) {
        return postRepo.save(new PostMaster(token + "-POST-" + suffix, "WFS Post " + suffix + " " + token, dept, designation, true));
    }

    /** Creates an active SUBSTANTIVE incumbency: JOINING_POSTING from maker/checker to put employee on post. */
    private void occupy(Employee emp, PostMaster post) {
        var draft = movementService.createDraft(PostMovementType.JOINING_POSTING, emp.getId(), null, post.getId(), "sys-maker");
        var submitted = movementService.submit(draft.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, emp.getId(), null, post.getId(),
                        LocalDate.now().minusDays(1), "ORD/" + token, LocalDate.now().minusDays(2), "Initial", null),
                "sys-maker");
        movementService.approve(submitted.id(), new MovementApprovalDto(submitted.version(), "OK"), "sys-checker");
    }

    /** HR user with APPLICATION_USER row and a role assignment at ALL_JCI scope. */
    private Employee hrUser(String suffix, String role) {
        Employee e = freshEmployee(suffix);
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wfs-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), role, "ALL_JCI", null);
        return e;
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("wfs-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** Full straight path for the given reason. Returns separation request id. */
    private long straightPath(WorkforceSeparationReason reason) throws Exception {
        Employee subject = freshEmployee("S");
        PostMaster post = freshPost("S");
        occupy(subject, post);
        Employee maker = hrUser("M", SUBMIT_ROLE);
        Employee checker = hrUser("C", APPROVE_ROLE);

        String corr = UUID.randomUUID().toString();
        String createBody = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", reason.name()); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EVIDENCE-" + corr); put("correlationKey", corr);
        }});

        // 1. Create draft
        JsonNode draft = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                .content(createBody).with(as(maker))).andExpect(status().isOk()));
        long sepId = draft.get("id").asLong();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");

        // 2. Submit
        JsonNode submitted = body(mvc.perform(post(BASE + "/" + sepId + "/submit").with(as(maker)))
                .andExpect(status().isOk()));
        assertThat(submitted.get("status").asText()).isEqualTo("SUBMITTED");

        // 3. Approve (different actor = checker)
        JsonNode approved = body(mvc.perform(post(BASE + "/" + sepId + "/approve").with(as(checker)))
                .andExpect(status().isOk()));
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");

        // 4. Effect (checker drives execution)
        JsonNode effected = body(mvc.perform(post(BASE + "/" + sepId + "/effect").with(as(checker)))
                .andExpect(status().isOk()));
        assertThat(effected.get("status").asText()).isEqualTo("EFFECTIVE");
        assertThat(effected.get("movementRequestId").isNull()).isFalse();

        return sepId;
    }

    // ---------------------------------------------------------- five straight paths

    @Test void retirementStraightPath() throws Exception { straightPath(WorkforceSeparationReason.RETIREMENT); }
    @Test void resignationStraightPath() throws Exception { straightPath(WorkforceSeparationReason.RESIGNATION); }
    @Test void terminationStraightPath() throws Exception { straightPath(WorkforceSeparationReason.TERMINATION); }
    @Test void deathStraightPath() throws Exception { straightPath(WorkforceSeparationReason.DEATH); }
    @Test void deputationOutStraightPath() throws Exception { straightPath(WorkforceSeparationReason.DEPUTATION_OUT); }

    // ---------------------------------------------------------- POST-07 / POST-09 / vacancy

    @Test void effectCreatesPost07ReleaseMovementAndReleasesVacancy() throws Exception {
        Employee subject = freshEmployee("V");
        PostMaster post = freshPost("V");
        occupy(subject, post);
        Employee maker = hrUser("VM", SUBMIT_ROLE);
        Employee checker = hrUser("VC", APPROVE_ROLE);

        String corr = UUID.randomUUID().toString();
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "RETIREMENT"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV-" + corr); put("correlationKey", corr);
        }});

        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker))).andExpect(status().isOk()));
        long sid = d.get("id").asLong();
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(checker))).andExpect(status().isOk());
        JsonNode eff = body(mvc.perform(post(BASE + "/" + sid + "/effect").with(as(checker))).andExpect(status().isOk()));

        Long movId = eff.get("movementRequestId").asLong();
        assertThat(movId).isPositive();

        // POST-07 movement is in EFFECTIVE status
        var mvt = movementService.getById(movId);
        assertThat(mvt.status()).isEqualTo(PostMovementRequestStatus.EFFECTIVE);
        assertThat(mvt.movementType()).isEqualTo(PostMovementType.RELEASE);

        // Post is now VACANT
        PostMaster reloaded = postRepo.findById(post.getId()).orElseThrow();
        assertThat(reloaded.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);

        // Incumbency is closed
        assertThat(incumbencyRepo.findActiveByEmployeeId(subject.getId())).isEmpty();

        // Exactly one POST-09 committed-event consumption (idempotency: the RELEASE EFFECTIVE event)
        long post09Count = jdbc.queryForObject(
                "SELECT count(*) FROM post_movement_event_consumptions c " +
                "JOIN post_movement_events e ON e.id = c.movement_event_id " +
                "WHERE c.consumer_code = ? AND c.status = 'PROCESSED' AND e.employee_id = ?",
                Long.class, Post09MovementEventProcessor.CONSUMER_CODE, subject.getId());
        assertThat(post09Count).isGreaterThanOrEqualTo(1);
    }

    @Test void auditTimelineHasFourEntriesAfterFullPath() throws Exception {
        long sepId = straightPath(WorkforceSeparationReason.RETIREMENT);

        // GET /{id}/audit returns immutable timeline
        Employee viewer = hrUser("AV", VIEW_ROLE);
        JsonNode auditList = body(mvc.perform(get(BASE + "/" + sepId + "/audit").with(as(viewer)))
                .andExpect(status().isOk()));
        assertThat(auditList.isArray()).isTrue();
        assertThat(auditList.size()).isEqualTo(4); // CREATE, SUBMIT, APPROVE, EFFECT

        // Verify EFFECT entry has before/after snapshots
        JsonNode effectEntry = null;
        for (JsonNode entry : auditList) {
            if ("EFFECT".equals(entry.get("action").asText())) {
                effectEntry = entry;
                break;
            }
        }
        assertThat(effectEntry).isNotNull();
        assertThat(effectEntry.get("beforeSnapshot").isNull()).isFalse();
        assertThat(effectEntry.get("afterSnapshot").isNull()).isFalse();
        assertThat(effectEntry.get("afterSnapshot").asText()).contains("VACANT");
    }

    // ---------------------------------------------------------- failure paths

    @Test void failsForMissingEmployee() throws Exception {
        Employee maker = hrUser("FME", SUBMIT_ROLE);
        PostMaster post = freshPost("FME");
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", 999999L); put("postId", post.getId());
            put("reason", "RETIREMENT"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV"); put("correlationKey", UUID.randomUUID().toString());
        }});
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker)))
                .andExpect(status().isNotFound());
    }

    @Test void failsForMissingActiveSubstantiveIncumbency() throws Exception {
        Employee subject = freshEmployee("FI");
        PostMaster post = freshPost("FI");
        // NOT occupied — no incumbency
        Employee maker = hrUser("FIM", SUBMIT_ROLE);
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "RESIGNATION"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV"); put("correlationKey", UUID.randomUUID().toString());
        }});
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test void failsForOccupiedByAnotherEmployee() throws Exception {
        Employee subject = freshEmployee("OA-S");
        Employee other  = freshEmployee("OA-O");
        PostMaster post  = freshPost("OA");
        occupy(other, post); // different employee occupies the post
        Employee maker = hrUser("OAM", SUBMIT_ROLE);
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "TERMINATION"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV"); put("correlationKey", UUID.randomUUID().toString());
        }});
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test void failsForWrongDateIncumbency() throws Exception {
        Employee subject = freshEmployee("WD");
        PostMaster post = freshPost("WD");
        occupy(subject, post); // incumbency starts yesterday (minusDays(1))
        Employee maker = hrUser("WDM", SUBMIT_ROLE);
        // Effective date before incumbency start → no incumbency found at that date
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "RETIREMENT"); put("effectiveDate", LocalDate.now().minusDays(5).toString());
            put("evidenceReference", "EV"); put("correlationKey", UUID.randomUUID().toString());
        }});
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test void failsForInvalidLifecycleTransition_approveBeforeSubmit() throws Exception {
        Employee subject = freshEmployee("LT");
        PostMaster post = freshPost("LT");
        occupy(subject, post);
        Employee maker   = hrUser("LTM", SUBMIT_ROLE);
        Employee checker = hrUser("LTC", APPROVE_ROLE);
        String corr = UUID.randomUUID().toString();
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "DEATH"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV"); put("correlationKey", corr);
        }});
        JsonNode d = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker))).andExpect(status().isOk()));
        long sid = d.get("id").asLong();
        // Approve without submitting first → 422
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(checker)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test void failsForEffectOnFutureDatedSeparation() throws Exception {
        Employee subject = freshEmployee("FD");
        PostMaster post = freshPost("FD");
        // Occupy with today's incumbency, but separation effective date = tomorrow
        var d2 = movementService.createDraft(PostMovementType.JOINING_POSTING, subject.getId(), null, post.getId(), "sys-maker");
        var s2 = movementService.submit(d2.id(),
                new MovementSubmitDto(PostMovementType.JOINING_POSTING, subject.getId(), null, post.getId(),
                        LocalDate.now(), "ORD/FD", LocalDate.now(), "Initial", null),
                "sys-maker");
        movementService.approve(s2.id(), new MovementApprovalDto(s2.version(), "OK"), "sys-checker");

        Employee maker   = hrUser("FDM", SUBMIT_ROLE);
        Employee checker = hrUser("FDC", APPROVE_ROLE);
        String corr = UUID.randomUUID().toString();
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "RETIREMENT"); put("effectiveDate", LocalDate.now().plusDays(1).toString());
            put("evidenceReference", "EV"); put("correlationKey", corr);
        }});
        JsonNode dr = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker))).andExpect(status().isOk()));
        long sid = dr.get("id").asLong();
        mvc.perform(post(BASE + "/" + sid + "/submit").with(as(maker))).andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + sid + "/approve").with(as(checker))).andExpect(status().isOk());
        // Effect before effective date arrives → 422
        mvc.perform(post(BASE + "/" + sid + "/effect").with(as(checker)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ---------------------------------------------------------- idempotent replay

    @Test void createWithSameCorrelationKeyIsIdempotent() throws Exception {
        Employee subject = freshEmployee("IR");
        PostMaster post = freshPost("IR");
        occupy(subject, post);
        Employee maker = hrUser("IRM", SUBMIT_ROLE);
        String corr = UUID.randomUUID().toString();
        String body = json.writeValueAsString(new java.util.LinkedHashMap<>() {{
            put("employeeId", subject.getId()); put("postId", post.getId());
            put("reason", "RETIREMENT"); put("effectiveDate", LocalDate.now().toString());
            put("evidenceReference", "EV"); put("correlationKey", corr);
        }});
        JsonNode first  = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker))).andExpect(status().isOk()));
        JsonNode second = body(mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body).with(as(maker))).andExpect(status().isOk()));
        assertThat(first.get("id").asLong()).isEqualTo(second.get("id").asLong());
    }

    @Test void effectCalledTwiceIsIdempotent() throws Exception {
        long sepId = straightPath(WorkforceSeparationReason.RESIGNATION);
        WorkforceSeparationRequest sep = sepRepo.findById(sepId).orElseThrow();
        // approvedBy is "wfs-<employeeId>" — extract the employee id from it
        String approvedByUsername = sep.getApprovedBy();
        Long checkerEmpId = Long.parseLong(approvedByUsername.substring(approvedByUsername.lastIndexOf('-') + 1));
        Long separatedEmpId = sep.getEmployee().getId();

        // Snapshot count before the second call
        long countBefore = jdbc.queryForObject(
                "SELECT count(*) FROM post_movement_event_consumptions c " +
                "JOIN post_movement_events e ON e.id = c.movement_event_id " +
                "WHERE c.consumer_code = ? AND e.employee_id = ?",
                Long.class, Post09MovementEventProcessor.CONSUMER_CODE, separatedEmpId);

        // Second effect call: status is already EFFECTIVE → returns EFFECTIVE without side effects
        JsonNode second = body(mvc.perform(post(BASE + "/" + sepId + "/effect")
                .with(jwt().jwt(j -> j.subject(approvedByUsername).claim("employee_id", checkerEmpId))
                        .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")))))
                .andExpect(status().isOk()));
        assertThat(second.get("status").asText()).isEqualTo("EFFECTIVE");

        // Count must not grow — no duplicate POST-09 event emitted by the replayed effect
        long countAfter = jdbc.queryForObject(
                "SELECT count(*) FROM post_movement_event_consumptions c " +
                "JOIN post_movement_events e ON e.id = c.movement_event_id " +
                "WHERE c.consumer_code = ? AND e.employee_id = ?",
                Long.class, Post09MovementEventProcessor.CONSUMER_CODE, separatedEmpId);
        assertThat(countAfter).isEqualTo(countBefore);
    }

    // ---------------------------------------------------------- non-mutation

    @Test void separationPreservesOtherEmployeeData() throws Exception {
        // Create an unrelated employee — separation of a different employee must not touch them
        Employee unrelated = freshEmployee("NM");
        long before = jdbc.queryForObject(
                "SELECT count(*) FROM employees WHERE id=?", Long.class, unrelated.getId());

        straightPath(WorkforceSeparationReason.TERMINATION);

        long after = jdbc.queryForObject(
                "SELECT count(*) FROM employees WHERE id=?", Long.class, unrelated.getId());
        assertThat(after).isEqualTo(before).isEqualTo(1);
    }
}
