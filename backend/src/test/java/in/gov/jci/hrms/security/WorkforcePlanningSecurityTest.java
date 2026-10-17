package in.gov.jci.hrms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * HTTP fail-closed admission: persisted RBAC maker/checker/viewer transitions, self-approval
 * denial, wrong-permission denial, and JWT role-claim bypass denial.
 * Never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WorkforcePlanningSecurityTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 200_000));
    private static final String BASE = "/api/v1/workforce-planning";
    private static final String EX_BASE = "/api/v1/workforce-planning/exceptions";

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
        dept = deptRepo.save(new Department("WPSEC" + n, "WP Sec Dept " + n));
        designation = designationRepo.save(new Designation("WP Sec Off " + n));
    }

    // ----------------------------------------------------------------- unauthenticated

    @Test
    void unauthenticatedPlanningReadIsDenied() throws Exception {
        mvc.perform(get(BASE + "/position")).andExpect(status().isUnauthorized());
    }

    @Test
    void unauthenticatedForecastIsDenied() throws Exception {
        mvc.perform(get(BASE + "/forecast")
                .param("from", "2027-01-01").param("to", "2027-12-31"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unauthenticatedExceptionCreateIsDenied() throws Exception {
        mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"F\",\"reason\":\"R\",\"evidenceReference\":\"E\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ----------------------------------------------------------------- wrong-permission denial

    @Test
    void noPermission_forbiddenOnPlanningRead() throws Exception {
        Employee nobody = freshEmployee();
        mvc.perform(get(BASE + "/position").with(asEmployee(nobody)))
                .andExpect(status().isForbidden());
    }

    @Test
    void noPermission_forbiddenOnForecast() throws Exception {
        Employee nobody = freshEmployee();
        mvc.perform(get(BASE + "/forecast").param("from", "2027-01-01").param("to", "2027-12-31")
                .with(asEmployee(nobody)))
                .andExpect(status().isForbidden());
    }

    @Test
    void noPermission_forbiddenOnExceptionCreate() throws Exception {
        Employee nobody = freshEmployee();
        mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"F\",\"reason\":\"R\",\"evidenceReference\":\"E\"}")
                .with(asEmployee(nobody)))
                .andExpect(status().isForbidden());
    }

    @Test
    void submitPermissionOnly_forbiddenOnApprove() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS"); // WORKFORCE_PLANNING_EXCEPTION_SUBMIT only
        long exId = createAndSubmitException(maker);

        Employee anotherMaker = hrUser("HR_ADMIN_PERS");
        mvc.perform(post(EX_BASE + "/" + exId + "/approve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"ok\"}")
                .with(asEmployee(anotherMaker)))
                .andExpect(status().isForbidden());
    }

    @Test
    void approvePermissionOnly_forbiddenOnCreate() throws Exception {
        Employee checker = hrUser("HR_ADMIN");
        mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"F\",\"reason\":\"R\",\"evidenceReference\":\"E\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isForbidden());
    }

    @Test
    void approvePermissionOnly_forbiddenOnSubmit() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        long exId = createException(maker);

        Employee checker = hrUser("HR_ADMIN");
        mvc.perform(post(EX_BASE + "/" + exId + "/submit")
                .with(asEmployee(checker)))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------- permitted maker paths

    @Test
    void makerWithSubmitPermission_canCreateEditAndSubmitException() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");

        // Create
        var created = json.readTree(mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"FIND-1\",\"reason\":\"Reason one\",\"evidenceReference\":\"EV-1\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        long exId = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");

        // Edit
        mvc.perform(put(EX_BASE + "/" + exId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"FIND-2\",\"reason\":\"Reason updated\",\"evidenceReference\":\"EV-2\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isOk());

        // Submit
        var submitted = json.readTree(mvc.perform(post(EX_BASE + "/" + exId + "/submit")
                .with(asEmployee(maker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(submitted.get("status").asText()).isEqualTo("SUBMITTED");
    }

    // ----------------------------------------------------------------- permitted checker paths

    @Test
    void checkerWithApprovePermission_canApproveSubmittedException() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee checker = hrUser("HR_ADMIN");
        long exId = createAndSubmitException(maker);

        var approved = json.readTree(mvc.perform(post(EX_BASE + "/" + exId + "/approve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Approved OK\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
    }

    @Test
    void checkerCanReturnException() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee checker = hrUser("HR_ADMIN");
        long exId = createAndSubmitException(maker);

        var returned = json.readTree(mvc.perform(post(EX_BASE + "/" + exId + "/return")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Needs more evidence\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(returned.get("status").asText()).isEqualTo("RETURNED");
    }

    @Test
    void checkerCanRejectException() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee checker = hrUser("HR_ADMIN");
        long exId = createAndSubmitException(maker);

        var rejected = json.readTree(mvc.perform(post(EX_BASE + "/" + exId + "/reject")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Not justified\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
    }

    // ----------------------------------------------------------------- self-approval denial

    @Test
    void makerCannotSelfApproveOwnSubmission() throws Exception {
        // Grant maker BOTH submit AND approve permissions to bypass controller RBAC
        Employee maker = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(maker, subjectOf(maker)));
        grantRole(u, "HR_ADMIN_PERS"); // submit permission
        grantRole(u, "HR_ADMIN");       // approve permission

        long exId = createAndSubmitExceptionAs(maker);

        // Same actor attempts to approve → 422 (business rule: independent decision required)
        mvc.perform(post(EX_BASE + "/" + exId + "/approve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"self-approve\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ----------------------------------------------------------------- resubmit after return

    @Test
    void maker_canResubmitReturnedException() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee checker = hrUser("HR_ADMIN");
        long exId = createAndSubmitException(maker);

        // Checker returns it
        mvc.perform(post(EX_BASE + "/" + exId + "/return")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Needs more evidence\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isOk());

        // Maker edits and resubmits
        mvc.perform(put(EX_BASE + "/" + exId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"FIND-R\",\"reason\":\"Updated reason\",\"evidenceReference\":\"EV-R\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isOk());

        var resubmitted = json.readTree(mvc.perform(post(EX_BASE + "/" + exId + "/submit")
                .with(asEmployee(maker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(resubmitted.get("status").asText()).isEqualTo("SUBMITTED");
    }

    // ----------------------------------------------------------------- JWT role-claim bypass

    @Test
    void jwtRoleClaimAloneCannotBypassDatabasePermission() throws Exception {
        // A JWT carrying ROLE_ADMIN or ROLE_HR_ADMIN in its authorities, but NO database role assignment → 403
        Employee emp = freshEmployee();
        // No ApplicationUser row, no role assignment → not authorized by DB

        mvc.perform(get(BASE + "/position")
                .with(jwt().jwt(j -> j.subject(subjectOf(emp))
                        .claim("employee_id", emp.getId()))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"),
                                new SimpleGrantedAuthority("ROLE_HR_ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void jwtRoleClaimWithWrongDbRole_forbiddenOnPlanningException() throws Exception {
        // Employee has a DB role that grants no workforce planning permissions
        int n = SEQ.incrementAndGet();
        Employee emp = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(emp, subjectOf(emp)));
        // HR_MAKER_PERS has no POST_MASTER_VIEW or WORKFORCE_PLANNING_* permissions
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                u.getId(), "HR_MAKER_PERS", "ALL_JCI", null);

        mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"F\",\"reason\":\"R\",\"evidenceReference\":\"E\"}")
                .with(asEmployee(emp)))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------- planning/timeline access protection

    @Test
    void viewerWithOnlyPlanningViewPermission_canAccessTimelineButNotCreateExceptions() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee viewer = hrUser("AUDITOR");
        long exId = createAndSubmitException(maker);

        // AUDITOR has WORKFORCE_PLANNING_VIEW → can access timeline
        mvc.perform(get(EX_BASE + "/" + exId + "/timeline")
                .with(asEmployee(viewer)))
                .andExpect(status().isOk());

        // AUDITOR does NOT have WORKFORCE_PLANNING_EXCEPTION_SUBMIT → forbidden on create
        mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"F\",\"reason\":\"R\",\"evidenceReference\":\"E\"}")
                .with(asEmployee(viewer)))
                .andExpect(status().isForbidden());
    }

    @Test
    void immutableAuditTimeline_hasActionActorAndTimestamp() throws Exception {
        Employee maker = hrUser("HR_ADMIN_PERS");
        Employee checker = hrUser("HR_ADMIN");
        long exId = createAndSubmitException(maker);

        // Approve
        mvc.perform(post(EX_BASE + "/" + exId + "/approve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"remarks\":\"Timeline test\"}")
                .with(asEmployee(checker)))
                .andExpect(status().isOk());

        JsonNode timeline = json.readTree(mvc.perform(get(EX_BASE + "/" + exId + "/timeline")
                .with(asEmployee(checker)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(timeline.isArray()).isTrue();
        assertThat(timeline.size()).isGreaterThanOrEqualTo(3); // CREATED, SUBMITTED, APPROVED
        for (JsonNode entry : timeline) {
            assertThat(entry.get("action").asText()).isNotBlank();
            assertThat(entry.get("actor").asText()).isNotBlank();
            assertThat(entry.get("occurredAt").asText()).isNotBlank();
        }
    }

    // ----------------------------------------------------------------- helpers

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("WPSEC-E" + n, "WPSFirst", "WPSLast" + n,
                n + "@wpsec.test", LocalDate.of(2000, 1, 1), dept, designation);
        e.setCpfAcNo("WPSC" + n);
        e.setPanNumber(String.format("WPSEC%04dQ", n % 10000));
        return employeeRepo.save(e);
    }

    private Employee hrUser(String role) {
        Employee e = freshEmployee();
        ApplicationUser u = userRepo.save(new ApplicationUser(e, subjectOf(e)));
        grantRole(u, role);
        return e;
    }

    private void grantRole(ApplicationUser u, String role) {
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                u.getId(), role, "ALL_JCI", null);
    }

    private String subjectOf(Employee e) {
        return "wpsec-" + e.getId();
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asEmployee(Employee e) {
        return jwt().jwt(j -> j.subject(subjectOf(e)).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private long createException(Employee maker) throws Exception {
        var r = json.readTree(mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"FIND-SEC\",\"reason\":\"Security test reason\",\"evidenceReference\":\"EV-SEC\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        return r.get("id").asLong();
    }

    private long createAndSubmitException(Employee maker) throws Exception {
        long id = createException(maker);
        mvc.perform(post(EX_BASE + "/" + id + "/submit").with(asEmployee(maker)))
                .andExpect(status().isOk());
        return id;
    }

    private long createAndSubmitExceptionAs(Employee maker) throws Exception {
        var r = json.readTree(mvc.perform(post(EX_BASE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"findingReference\":\"FIND-SELF\",\"reason\":\"Self approve test\",\"evidenceReference\":\"EV-SELF\"}")
                .with(asEmployee(maker)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        long id = r.get("id").asLong();
        mvc.perform(post(EX_BASE + "/" + id + "/submit").with(asEmployee(maker)))
                .andExpect(status().isOk());
        return id;
    }
}
