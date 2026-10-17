package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-3 + LTC-5 end-to-end workflow controller tests.
 *
 * <p>Uses real role codes (HR_ADMIN_PERS, HR_ADMIN, HR_MAKER_PERS) so that the service-level
 * authority checks (which query role codes directly) pass correctly. V172 migration already
 * seeds the LTC permissions to these roles, so no manual permission seeding is needed.
 *
 * <p>Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LtcWorkflowIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 700_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    // Within the 2026-2029 entitlement block (validity start = 2026-01-01).
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);

    private static final String PORTAL_BASE    = "/api/v1/ltc/portal";
    private static final String WORKBENCH_BASE = "/api/v1/ltc/workbench";

    // Real role codes — service routing checks use these directly.
    private static final String ROLE_HR_ADMIN_PERS = "HR_ADMIN_PERS";
    private static final String ROLE_HR_ADMIN      = "HR_ADMIN";
    private static final String ROLE_HR_MAKER_PERS = "HR_MAKER_PERS";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired GradeScaleMasterRepository gradeRepo;
    @Autowired LtcEntitlementLedgerRepository entitlementRepo;
    @Autowired LtcSanctionLedgerRepository sanctionLedgerRepo;
    @Autowired LtcEntitlementService entitlementService;
    @Autowired LtcApplicationService applicationService;
    @Autowired EmployeeAddressRepository addressRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        // Test-only authoritative TA/DA configuration; V175 deliberately seeds no business rules.
        jdbc.update("INSERT INTO tada_policy(policy_code,policy_name,office_order_no,office_order_date,effective_from,status) VALUES ('JCI_TADA_2017','Test policy','TEST/ORDER','2017-04-17','2017-04-01','ACTIVE') ON CONFLICT (policy_code) DO NOTHING");
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'RAIL','CONVENTIONAL',true,'RAIL_AC_1','AC First' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
        // Multi-modal journey-leg tests (§2/§3): BLC-C also resolves AIR/STANDARD and RAIL/CHAIR_CAR.
        // ROAD is deliberately left unseeded — no authoritative road entitlement config exists.
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'AIR','STANDARD',true,'AIR_ECONOMY','Economy' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
        jdbc.update("INSERT INTO tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) SELECT p.id,g.id,'RAIL','CHAIR_CAR',true,'RAIL_CC','Chair Car' FROM tada_policy p CROSS JOIN grade_scale_master g WHERE p.policy_code='JCI_TADA_2017' AND g.scale_code='BLC-C' ON CONFLICT (policy_id,grade_scale_id,journey_mode,travel_category) DO NOTHING");
        int n = SEQ.incrementAndGet();
        dept  = deptRepo.save(new Department("LTCWF-D" + n, "LTC WF Dept " + n));
        desig = designationRepo.save(new Designation("LTCWF Officer " + n));
        // Ensure USER role has LTC_APPLICATION_SUBMIT — V172 migration seeds this, idempotent here.
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
    }

    // ── DB isolation proof ─────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    @Test
    void employeeFilteringPreservesHrLedgerAndRestore() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee officer = hrPersEmployee("FILTER");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        entitlementService.markUnavailable(ent.getId(), "Presentation filter test");
        String path = PORTAL_BASE + "/employee/" + applicant.getEmployeeCode() + "/entitlements";
        JsonNode employeeView = body(mvc.perform(get(path).with(as(applicant))).andExpect(status().isOk()));
        assertThat(employeeView.get("entries").toString()).doesNotContain("UNAVAILABLE");
        JsonNode hrView = body(mvc.perform(get("/api/v1/ltc/entitlement/" + applicant.getId() + "/summary")
                .with(as(officer))).andExpect(status().isOk()));
        assertThat(hrView.get("entries").toString()).contains("UNAVAILABLE");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus()).isEqualTo(LtcEntitlementStatus.UNAVAILABLE);
        entitlementService.restoreAvailability(ent.getId(), "Restore test", EVAL_DATE);
        assertThat(body(mvc.perform(get(path).with(as(applicant))).andExpect(status().isOk()))
                .get("entries").toString()).contains("AVAILABLE");
    }

    @Test
    void portalSupportingReadsAreSelfScoped() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee other = selfServiceEmployee();
        availableEntitlement(applicant);
        String base = PORTAL_BASE + "/employee/" + applicant.getEmployeeCode();
        mvc.perform(get(base + "/entitlements").with(as(applicant))).andExpect(status().isOk());
        mvc.perform(get(base + "/context").with(as(applicant))).andExpect(status().isOk());
        mvc.perform(get(base + "/leaves").with(as(applicant))).andExpect(status().isOk());
        mvc.perform(get(base + "/entitlements").with(as(other))).andExpect(status().isForbidden());
        mvc.perform(get(base + "/context").with(as(other))).andExpect(status().isForbidden());
        Employee officer = hrPersEmployee("CONTEXT");
        long id=createAndSubmit(applicant,entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(applicant.getId()).stream().filter(e->e.getStatus()==LtcEntitlementStatus.AVAILABLE).findFirst().orElseThrow());
        mvc.perform(get(WORKBENCH_BASE + "/applications/" + id + "/context").with(as(officer))).andExpect(status().isOk());
        mvc.perform(get(WORKBENCH_BASE + "/applications/" + id + "/context").with(as(applicant))).andExpect(status().isForbidden());
    }

    @Test
    void returnedApplicationCanBeCorrectedAndResubmittedFromPortal() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee officer = hrPersEmployee("CORRECTION");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long id = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + id + "/take-up-scrutiny").with(as(officer))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + id + "/return").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Correct destination\"}").with(as(officer))).andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(portalPath(applicant.getEmployeeCode()) + "/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"journeyTo\":\"Kolkata\",\"selectedTravellerIds\":[]}").with(as(applicant))).andExpect(status().isOk());
        JsonNode response=body(mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + id + "/resubmit").header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant))).andExpect(status().isOk()));
        assertThat(response.get("journeyTo").asText()).isEqualTo("Kolkata");
        assertThat(response.get("status").asText()).isEqualTo("SUBMITTED");
        mvc.perform(get(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode() + "/applications/" + id + "/history").with(as(applicant))).andExpect(status().isOk());
    }

    // ── Fixtures ──────────────────────────────────────────────────────────────

    private Employee freshEmployee(String prefix) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("LTCW" + n, "First" + n, "Last" + n,
                n + prefix + "@wf.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFW" + n);
        e.setPanNumber("ABCLW" + String.format("%04d", n % 10000) + "W");
        return employeeRepo.save(e);
    }

    private Employee userWithRole(String prefix, String roleCode) {
        Employee e = freshEmployee(prefix);
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wf-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), roleCode, "ALL_JCI", null);
        return e;
    }

    /** Self-service employee — USER role with SELF scope (submit own applications only). */
    private Employee selfServiceEmployee() {
        Employee e = freshEmployee("EMP");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wf-" + e.getId()));
        // SELF scope ensures scope check passes only when callerEmployeeId == targetEmployeeId
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        return e;
    }

    /** HR_ADMIN_PERS: VIEW + SCRUTINIZE + SANCTION (conflict-routing sanction). */
    private Employee hrPersEmployee(String tag) {
        return userWithRole(tag, ROLE_HR_ADMIN_PERS);
    }

    /** HR_ADMIN: VIEW + SANCTION (normal-routing sanctioner). */
    private Employee hrAdminEmployee(String tag) {
        return userWithRole(tag, ROLE_HR_ADMIN);
    }

    /** HR_MAKER_PERS: VIEW + SCRUTINIZE (conflict-routing scrutineer). */
    private Employee hrMakerEmployee(String tag) {
        return userWithRole(tag, ROLE_HR_MAKER_PERS);
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        // LTC-1 eligibility requires a home town or permanent address.
        addressRepo.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "456 Test Ave", "Patna", "Patna", "Bihar", "800001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE).findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement for test setup"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("wf-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String portalPath(String employeeCode) {
        return PORTAL_BASE + "/employee/" + employeeCode + "/applications";
    }

    private String draftBody(LtcEntitlementLedger ent) throws Exception {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Patna");
        m.put("journeyMode", "RAIL");
        m.put("travelCategory", "CONVENTIONAL");
        m.put("journeyBusinessDate", "2026-01-01");
        m.put("remarks", "Annual LTC test");
        return json.writeValueAsString(m);
    }

    /** Creates a DRAFT and submits it; sets applicationService clock to EVAL_DATE. */
    private long createAndSubmit(Employee applicant, LtcEntitlementLedger ent) throws Exception {
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();
        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());
        return appId;
    }

    // ── tc_w01: Full normal path DRAFT→SUBMIT→SCRUTINY→RECOMMEND→SANCTION BLOCKED ─────
    // Applicant has no grade scale → TA/DA UNRESOLVED → sanction is fail-closed.
    // Application reaches RECOMMENDED; sanction returns 400; entitlement stays RESERVED.

    @Test
    void tc_w01_fullNormalPath_sanctionBlockedByTada_entitlementStaysReserved() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERS01");
        Employee hrAdmin = hrAdminEmployee("ADMIN01");

        long appId = createAndSubmit(applicant, ent);

        // Take up scrutiny (HR_ADMIN_PERS)
        JsonNode underScrutiny = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(underScrutiny.get("status").asText()).isEqualTo("UNDER_SCRUTINY");

        // Recommend (HR_ADMIN_PERS)
        JsonNode recommended = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(recommended.get("status").asText()).isEqualTo("RECOMMENDED");

        // Sanction attempt → 400 (TA/DA NOT_CONFIGURED blocks it)
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isBadRequest());

        // Application stays RECOMMENDED; entitlement stays RESERVED (not consumed)
        JsonNode current = body(mvc.perform(
                get(WORKBENCH_BASE + "/applications/" + appId).with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(current.get("status").asText()).isEqualTo("RECOMMENDED");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.RESERVED);
    }

    // ── tc_w02: Return / resubmit releases then re-reserves entitlement ────────

    @Test
    void tc_w02_returnAndResubmitPath_releasesAndRereservesEntitlement() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers = hrPersEmployee("PERS02");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers)))
                .andExpect(status().isOk());

        // Return with reason
        LinkedHashMap<String, Object> retBody = new LinkedHashMap<>();
        retBody.put("reason", "Please provide travel dates");
        JsonNode returned = body(mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/return")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(retBody)).with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(returned.get("status").asText()).isEqualTo("RETURNED");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);

        // Resubmit re-reserves the entitlement
        JsonNode resubmitted = body(mvc.perform(
                post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/resubmit")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .with(as(applicant)))
                .andExpect(status().isOk()));
        assertThat(resubmitted.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.RESERVED);
    }

    // ── tc_w03: Rejection releases entitlement ────────────────────────────────

    @Test
    void tc_w03_rejectionPath_releasesEntitlement() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERS03");
        Employee hrAdmin = hrAdminEmployee("ADMIN03");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        LinkedHashMap<String, Object> rejectBody = new LinkedHashMap<>();
        rejectBody.put("reason", "Insufficient documentation");
        JsonNode rejected = body(mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/reject")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rejectBody)).with(as(hrAdmin)))
                .andExpect(status().isOk()));
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    // ── tc_w04: Action history records all transitions in order ───────────────
    // Sanction is blocked by TA/DA fail-closed (NOT_CONFIGURED), so we drive the full
    // lifecycle through REJECT instead: SUBMIT → SCRUTINY → RECOMMEND → REJECT = 4 actions.

    @Test
    void tc_w04_actionHistory_recordsAllTransitionsInOrder() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERS04");
        Employee hrAdmin = hrAdminEmployee("ADMIN04");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        LinkedHashMap<String, Object> rejectBody = new LinkedHashMap<>();
        rejectBody.put("reason", "Rejected for history test");
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/reject")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(rejectBody))
                .with(as(hrAdmin))).andExpect(status().isOk());

        JsonNode history = body(mvc.perform(
                get(WORKBENCH_BASE + "/applications/" + appId + "/history").with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(history.isArray()).isTrue();
        assertThat(history.size()).isEqualTo(4); // SUBMIT + TAKE_UP_SCRUTINY + RECOMMEND + REJECT
        assertThat(history.get(0).get("actionType").asText()).isEqualTo("SUBMIT");
        assertThat(history.get(3).get("actionType").asText()).isEqualTo("REJECT");
    }

    // ── tc_w05: USER (no SCRUTINIZE permission) → 403 ────────────────────────

    @Test
    void tc_w05_userWithoutScrutinize_cannotScrutinize_403() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee plainUser = selfServiceEmployee(); // only USER role, no SCRUTINIZE

        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(plainUser)))
                .andExpect(status().isForbidden());
    }

    // ── tc_w06: HR_ADMIN has SANCTION but not SCRUTINIZE → 403 ───────────────

    @Test
    void tc_w06_hrAdmin_cannotScrutinize_403() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrAdmin = hrAdminEmployee("ADMIN06"); // VIEW + SANCTION, no SCRUTINIZE

        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrAdmin)))
                .andExpect(status().isForbidden());
    }

    // ── tc_w07: Workbench queue includes submitted apps ───────────────────────

    @Test
    void tc_w07_workbenchQueue_includesSubmittedApp() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers = hrPersEmployee("PERS07");

        long appId = createAndSubmit(applicant, ent);

        JsonNode queue = body(mvc.perform(get(WORKBENCH_BASE + "/queue").with(as(hrPers)))
                .andExpect(status().isOk()));
        assertThat(queue.isArray()).isTrue();
        boolean found = false;
        for (JsonNode app : queue) {
            if (app.get("id").asLong() == appId) { found = true; break; }
        }
        assertThat(found).as("submitted application should appear in workbench queue").isTrue();
    }

    // ── tc_w08: Employee cannot view another employee's portal apps ───────────

    @Test
    void tc_w08_employee_cannotViewOthersApps_403() throws Exception {
        Employee emp1 = selfServiceEmployee();
        Employee emp2 = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp1);
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        mvc.perform(post(portalPath(emp1.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(emp1)))
                .andExpect(status().isOk());

        // emp2 tries to list emp1's applications — scope mismatch → 403
        mvc.perform(get(PORTAL_BASE + "/employee/" + emp1.getEmployeeCode() + "/applications").with(as(emp2)))
                .andExpect(status().isForbidden());
    }

    // ── tc_w09: Double-submit with same idempotency key is idempotent ─────────

    @Test
    void tc_w09_doubleSubmit_idempotent_noDoubleReservation() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));

        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();
        String key = UUID.randomUUID().toString();

        JsonNode s1 = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", key).with(as(applicant))).andExpect(status().isOk()));
        JsonNode s2 = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", key).with(as(applicant))).andExpect(status().isOk()));

        assertThat(s1.get("id").asLong()).isEqualTo(s2.get("id").asLong());
        assertThat(s1.get("applicationRef").asText()).isEqualTo(s2.get("applicationRef").asText());
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.RESERVED); // reserved once, not twice
    }

    // ── tc_w10: Conflict routing — HR_ADMIN_PERS applicant → HR_MAKER_PERS scrutinizes

    @Test
    void tc_w10_conflictRouting_hrPersApplicant_makerMustScrutinize() throws Exception {
        // Applicant holds HR_ADMIN_PERS → computeScrutinyRoute = CONFLICT_HR_ADMIN_PERS
        Employee conflictApplicant = freshEmployee("CONF10");
        ApplicationUser au = userRepo.save(new ApplicationUser(conflictApplicant, "wf-" + conflictApplicant.getId()));
        // USER for self-service submit + HR_ADMIN_PERS triggers conflict detection
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                au.getId(), "USER", "ALL_JCI", null);
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                au.getId(), ROLE_HR_ADMIN_PERS, "ALL_JCI", null);

        LtcEntitlementLedger ent = availableEntitlement(conflictApplicant);
        Employee hrMaker = hrMakerEmployee("MAKER10");

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        JsonNode draft = body(mvc.perform(post(portalPath(conflictApplicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(conflictApplicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();

        JsonNode submitted = body(mvc.perform(
                post(portalPath(conflictApplicant.getEmployeeCode()) + "/" + appId + "/submit")
                        .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(conflictApplicant)))
                .andExpect(status().isOk()));
        assertThat(submitted.get("scrutinyRoute").asText()).isEqualTo("CONFLICT_HR_ADMIN_PERS");

        // HR_MAKER_PERS can scrutinize (conflict routing requires HR_MAKER_PERS)
        JsonNode underScrutiny = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrMaker)))
                .andExpect(status().isOk()));
        assertThat(underScrutiny.get("status").asText()).isEqualTo("UNDER_SCRUTINY");
    }

    // ── tc_w11: Return without reason → 400 ──────────────────────────────────

    @Test
    void tc_w11_return_withoutReason_400() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers = hrPersEmployee("PERS11");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers)))
                .andExpect(status().isOk());

        LinkedHashMap<String, Object> noReason = new LinkedHashMap<>();
        noReason.put("reason", "");
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/return")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(noReason))
                .with(as(hrPers)))
                .andExpect(status().isBadRequest());
    }

    // ── tc_w12: TA/DA non-resolvable hard-blocks sanction (fail-closed) ─────────
    // Applicant has no grade scale → TA/DA UNRESOLVED → blocked with 400.

    @Test
    void tc_w12_tada_unresolved_hardBlocksSanction() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERS12");
        Employee hrAdmin = hrAdminEmployee("ADMIN12");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        // Sanction must be blocked (400) — non-resolvable TA/DA is a hard block, not informational
        String errorBody = mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(errorBody).containsIgnoringCase("TA/DA");
        assertThat(errorBody).containsIgnoringCase("sanction blocked");
    }

    // ── Gate E: Full sanction succeeds when grade scale present → snapshot captured ──
    // tc_w14: Employee with BLC-C grade scale + V175 policy → TA/DA RESOLVED →
    //         sanction succeeds (200); tadaJourneySnapshot is persisted on the ledger.
    // tc_w15: Re-fetch sanction ledger → snapshot value stable (Gate F immutability).

    @Test
    void tc_w14_gateE_sanctionSucceeds_withGradeScale_snapshotCaptured() throws Exception {
        // Arrange: employee with BLC-C grade scale (hierarchy 1, policy resolves RESOLVED)
        Employee applicant = selfServiceEmployeeWithBoardScale("GSCL14");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERSGSC14");
        Employee hrAdmin = hrAdminEmployee("ADMINGSC14");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        // Sanction succeeds — grade scale present + V175 policy seeded → TA/DA RESOLVED
        JsonNode sanctionResp = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isOk()));
        assertThat(sanctionResp.get("status").asText()).isEqualTo("SANCTIONED");
        long sanctionId = sanctionResp.get("sanctionId").asLong();
        assertThat(sanctionId).isPositive();

        // Sanction ledger must have tadaJourneySnapshot persisted (Gate E)
        LtcSanctionLedger ledger = sanctionLedgerRepo.findById(sanctionId).orElseThrow();
        assertThat(ledger.getTadaJourneySnapshot()).isNotNull();
        assertThat(ledger.getTadaJourneySnapshot()).contains("configurationState");
        assertThat(ledger.getTadaJourneySnapshot()).contains("RESOLVED");
        assertThat(ledger.getTadaJourneySnapshot()).contains("JCI_TADA_2017");
    }

    @Test
    void tc_w15_gateF_snapshotStableOnReFetch() throws Exception {
        // Same sanction path as tc_w14; verify re-fetch yields identical snapshot (Gate F).
        Employee applicant = selfServiceEmployeeWithBoardScale("GSCL15");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERSGSC15");
        Employee hrAdmin = hrAdminEmployee("ADMINGSC15");

        long appId = createAndSubmit(applicant, ent);
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());
        JsonNode resp = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isOk()));
        long sanctionId = resp.get("sanctionId").asLong();

        // First fetch
        LtcSanctionLedger first  = sanctionLedgerRepo.findById(sanctionId).orElseThrow();
        String snapshot1 = first.getTadaJourneySnapshot();
        assertThat(snapshot1).isNotNull();

        // Re-fetch: snapshot must be identical (immutable — never updated after INSERT)
        LtcSanctionLedger second = sanctionLedgerRepo.findById(sanctionId).orElseThrow();
        assertThat(second.getTadaJourneySnapshot()).isEqualTo(snapshot1);
    }

    // ── Multi-modal journey legs: per-leg sanction revalidation (§2/§3/§11) ─────

    private String legPath(String employeeCode, long appId) {
        return portalPath(employeeCode) + "/" + appId + "/legs";
    }

    private String legBody(String from, String to, String date, String mode, String category) throws Exception {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("fromPlace", from);
        m.put("toPlace", to);
        m.put("journeyDate", date);
        m.put("journeyMode", mode);
        m.put("travelCategory", category);
        return json.writeValueAsString(m);
    }

    @Test
    void tc_w16_multiModalJourney_sanctionSucceeds_perLegSnapshotPersisted() throws Exception {
        Employee applicant = selfServiceEmployeeWithBoardScale("MM16");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERSMM16");
        Employee hrAdmin = hrAdminEmployee("ADMINMM16");

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();

        mvc.perform(post(legPath(applicant.getEmployeeCode(), appId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(legBody("Kolkata", "Delhi", "2026-03-01", "AIR", "STANDARD"))
                .with(as(applicant))).andExpect(status().isOk());
        mvc.perform(post(legPath(applicant.getEmployeeCode(), appId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(legBody("Delhi", "Chandigarh", "2026-03-02", "RAIL", "CHAIR_CAR"))
                .with(as(applicant))).andExpect(status().isOk());

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());

        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        JsonNode sanctionResp = body(mvc.perform(
                post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isOk()));
        assertThat(sanctionResp.get("status").asText()).isEqualTo("SANCTIONED");
        assertThat(sanctionResp.get("journeyMode").asText()).isEqualTo("MULTI_MODAL");

        long sanctionId = sanctionResp.get("sanctionId").asLong();
        LtcSanctionLedger ledger = sanctionLedgerRepo.findById(sanctionId).orElseThrow();
        String snapshot = ledger.getTadaJourneySnapshot();
        assertThat(snapshot).contains("\"multiModal\"").contains("true");
        assertThat(snapshot).contains("AIR_ECONOMY");
        assertThat(snapshot).contains("RAIL_CC");

        // HR workbench can see every leg's resolved entitlement
        JsonNode legsResp = body(mvc.perform(get(WORKBENCH_BASE + "/applications/" + appId + "/legs").with(as(hrAdmin)))
                .andExpect(status().isOk()));
        assertThat(legsResp).hasSize(2);
        assertThat(legsResp.get(0).get("resolutionState").asText()).isEqualTo("RESOLVED");
        assertThat(legsResp.get(1).get("resolutionState").asText()).isEqualTo("RESOLVED");
    }

    @Test
    void tc_w17_multiModalJourney_sanctionBlocked_whenAnyLegUnresolved() throws Exception {
        Employee applicant = selfServiceEmployeeWithBoardScale("MM17");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers  = hrPersEmployee("PERSMM17");
        Employee hrAdmin = hrAdminEmployee("ADMINMM17");

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON).content(draftBody(ent)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();

        mvc.perform(post(legPath(applicant.getEmployeeCode(), appId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(legBody("Kolkata", "Delhi", "2026-03-01", "AIR", "STANDARD"))
                .with(as(applicant))).andExpect(status().isOk());
        // ROAD has no configured entitlement for any grade — this leg will not resolve.
        mvc.perform(post(legPath(applicant.getEmployeeCode(), appId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(legBody("Delhi", "Shimla", "2026-03-02", "ROAD", "STANDARD"))
                .with(as(applicant))).andExpect(status().isOk());

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers))).andExpect(status().isOk());
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers))).andExpect(status().isOk());

        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/sanction").with(as(hrAdmin)))
                .andExpect(status().isBadRequest());

        // Entitlement must remain RESERVED — sanction never silently proceeded with an unresolved leg.
        LtcEntitlementLedger afterBlocked = entitlementRepo.findById(ent.getId()).orElseThrow();
        assertThat(afterBlocked.getStatus()).isEqualTo(LtcEntitlementStatus.RESERVED);
    }

    /** Self-service employee with BLC-C (board-level) grade scale assigned to designation. */
    private Employee selfServiceEmployeeWithBoardScale(String tag) {
        GradeScaleMaster blcC = gradeRepo.findByScaleCode("BLC-C")
                .orElseThrow(() -> new IllegalStateException("BLC-C grade scale required (V48/V173.1)"));
        int n = SEQ.incrementAndGet();
        Designation d = new Designation("BLC-C Officer " + n);
        d.setGradeScale(blcC);
        Designation savedDesig = designationRepo.save(d);

        Employee e = new Employee("LTCG" + n, "First" + n, "Last" + n,
                n + tag + "@gscl.test", LocalDate.of(2000, 1, 1), dept, savedDesig);
        e.setCpfAcNo("CPFGSC" + n); // override hardcoded "CPF00001" to ensure uniqueness across tests
        e.setPanNumber(String.format("GWFSC%04dA", n % 10000)); // override hardcoded PAN for uniqueness
        Employee saved = employeeRepo.save(e);
        ApplicationUser u = userRepo.save(new ApplicationUser(saved, "wf-" + saved.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
        return saved;
    }

    // ── tc_w13: Current-authority revalidation — revoked role blocks action ───
    // Proves frozen scrutiny_route never preserves authority after role loss.
    // The DB is queried at action time; if HR_ADMIN_PERS is revoked between taking
    // up scrutiny and recommending, the recommend call must be rejected (403).

    @Test
    void tc_w13_currentAuthorityRevalidation_revokedRoleBlocksRecommend() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        Employee hrPers = hrPersEmployee("PERS13");

        long appId = createAndSubmit(applicant, ent);

        // hrPers takes up scrutiny — their HR_ADMIN_PERS assignment is active
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/take-up-scrutiny").with(as(hrPers)))
                .andExpect(status().isOk());

        // Revoke hrPers's HR_ADMIN_PERS role assignment at the DB level
        jdbc.update(
            "UPDATE user_role_assignments SET revoked_at = now() " +
            "WHERE user_id = (SELECT id FROM application_users WHERE employee_id = ?) AND role_code = ?",
            hrPers.getId(), ROLE_HR_ADMIN_PERS);

        // Recommend now fails — DB check at action time finds no active HR_ADMIN_PERS assignment
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/recommend").with(as(hrPers)))
                .andExpect(status().isForbidden());
    }
}
