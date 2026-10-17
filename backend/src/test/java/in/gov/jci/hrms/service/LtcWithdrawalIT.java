package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcSanctionCommand;
import in.gov.jci.hrms.dto.LtcSanctionResponse;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-7 Withdrawal/Cancellation integration tests.
 * NOT @Transactional at class level — post-sanction tests require real commits.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LtcWithdrawalIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 850_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);

    private static final String PORTAL_BASE    = "/api/v1/ltc/portal";
    private static final String WORKBENCH_BASE = "/api/v1/ltc/workbench";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired LtcEntitlementLedgerRepository entitlementRepo;
    @Autowired LtcEntitlementService entitlementService;
    @Autowired LtcApplicationService applicationService;
    @Autowired LtcSanctionService sanctionService;
    @Autowired EmployeeAddressRepository addressRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept  = deptRepo.save(new Department("LTCWD-D" + n, "LTC WD Dept " + n));
        desig = designationRepo.save(new Designation("LTCWD Officer " + n));
        // Idempotent: V173 migration seeds these; explicit here for test clarity.
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_WITHDRAW");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_APPLICATION_VIEW");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_APPLICATION_WITHDRAW_APPROVE");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN_PERS", "LTC_APPLICATION_VIEW");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN_PERS", "LTC_APPLICATION_WITHDRAW_APPROVE");
    }

    // ── DB isolation proof ─────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── Fixtures ───────────────────────────────────────────────────────────────

    private Employee freshEmployee(String prefix) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("WD-" + n, "Test" + n, "WDUser",
                n + prefix + "@wd.test", LocalDate.of(1990, 3, 15), dept, desig);
        e.setPanNumber("WDPAN" + String.format("%04d", n % 10000) + "W");
        e.setCpfAcNo("CPF-WD-" + n);
        return employeeRepo.save(e);
    }

    private Employee selfServiceEmployee() {
        Employee e = freshEmployee("EMP");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wd-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        return e;
    }

    private Employee hrAdminEmployee(String tag) {
        Employee e = freshEmployee(tag);
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wd-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN", "ALL_JCI", null);
        return e;
    }

    private Employee hrPersEmployee(String tag) {
        Employee e = freshEmployee(tag);
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "wd-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN_PERS", "ALL_JCI", null);
        return e;
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        addressRepo.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "1 Test Lane", "Bhopal", "Bhopal", "MP", "462001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("wd-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String portalPath(String employeeCode) {
        return PORTAL_BASE + "/employee/" + employeeCode + "/applications";
    }

    /** Creates a DRAFT and submits it via HTTP; sets applicationService clock to EVAL_DATE. */
    private long createAndSubmit(Employee applicant, LtcEntitlementLedger ent) throws Exception {
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Bhopal");
        m.put("remarks", "WD IT test");
        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();
        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());
        applicationService.setClock(Clock.system(IST));
        return appId;
    }

    /**
     * Creates a SANCTIONED application bypassing the TA/DA fail-closed check:
     * 1. Submit (reserves entitlement)
     * 2. sanctionAndConsume() directly
     * 3. Update application row to SANCTIONED + sanction_id via JDBC
     *
     * Returns [appId, sanctionId].
     */
    private long[] createSanctioned(Employee applicant, LtcEntitlementLedger ent) throws Exception {
        long appId = createAndSubmit(applicant, ent);
        LtcSanctionCommand cmd = new LtcSanctionCommand(
                ent.getId(), "WD-SANC-" + appId + "-" + UUID.randomUUID(),
                "New Delhi", "Bhopal",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10),
                1, null, null, null, null,
                null, "Director", null, "JS");
        LtcSanctionResponse sanction = sanctionService.sanctionAndConsume(cmd);
        jdbc.update("UPDATE ltc_applications SET status='SANCTIONED', sanction_id=? WHERE id=?",
                sanction.id(), appId);
        return new long[]{appId, sanction.id()};
    }

    // ── tc_wd01: Pre-sanction SUBMITTED → WITHDRAWN, entitlement released ──────

    @Test
    void tc_wd01_preSanction_submitted_withdrawn_entitlementReleased() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long appId = createAndSubmit(applicant, ent);

        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.RESERVED);

        JsonNode result = body(mvc.perform(post(portalPath(applicant.getEmployeeCode())
                + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Plans changed")))
                .with(as(applicant))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    // ── tc_wd02: Pre-sanction DRAFT → WITHDRAWN, no entitlement change ─────────

    @Test
    void tc_wd02_preSanction_draft_withdrawn_noEntitlementChange() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Bhopal");
        m.put("remarks", "Draft WD test");
        JsonNode draft = body(mvc.perform(post(portalPath(applicant.getEmployeeCode()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(as(applicant)))
                .andExpect(status().isOk()));
        applicationService.setClock(Clock.system(IST));
        long appId = draft.get("id").asLong();

        JsonNode result = body(mvc.perform(post(portalPath(applicant.getEmployeeCode())
                + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "No longer needed")))
                .with(as(applicant))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("WITHDRAWN");
        // Entitlement still AVAILABLE — was never reserved for a DRAFT
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    // ── tc_wd03: Wrong employee code → 4xx ────────────────────────────────────

    @Test
    void tc_wd03_wrongEmployeeCode_forbidden() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee other = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(portalPath(other.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Unauthorized attempt")))
                .with(as(other))).andExpect(status().is4xxClientError());
    }

    // ── tc_wd04: Cannot withdraw an already WITHDRAWN application ─────────────

    @Test
    void tc_wd04_alreadyWithdrawn_rejected() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "First withdrawal")))
                .with(as(applicant))).andExpect(status().isOk());

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Duplicate attempt")))
                .with(as(applicant))).andExpect(status().is4xxClientError());
    }

    // ── tc_wd05: Post-sanction → WITHDRAWAL_REQUESTED (pending HR review) ──────

    @Test
    void tc_wd05_postSanction_requestCreates_withdrawalRequested() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];

        JsonNode result = body(mvc.perform(post(portalPath(applicant.getEmployeeCode())
                + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Travel plans changed after sanction")))
                .with(as(applicant))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("WITHDRAWAL_REQUESTED");
        // Entitlement stays CONSUMED until HR approves
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.CONSUMED);
    }

    // ── tc_wd06: Post-sanction HR approval → WITHDRAWN, entitlement restored ───

    @Test
    void tc_wd06_postSanction_hrApproves_withdrawn_entitlementRestored() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRA01");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Plans changed")))
                .with(as(applicant))).andExpect(status().isOk());

        JsonNode result = body(mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Approved — valid reason")))
                .with(as(hrAdmin))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.AVAILABLE);
    }

    // ── tc_wd07: Post-sanction HR rejection → back to SANCTIONED ──────────────

    @Test
    void tc_wd07_postSanction_hrRejects_backToSanctioned() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRA02");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Plans changed")))
                .with(as(applicant))).andExpect(status().isOk());

        JsonNode result = body(mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/reject")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "LTC travel already booked")))
                .with(as(hrAdmin))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("SANCTIONED");
        assertThat(entitlementRepo.findById(ent.getId()).orElseThrow().getStatus())
                .isEqualTo(LtcEntitlementStatus.CONSUMED);
    }

    // ── tc_wd08: Double post-sanction withdrawal request rejected ─────────────

    @Test
    void tc_wd08_doubleWithdrawalRequest_rejected() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "First request")))
                .with(as(applicant))).andExpect(status().isOk());

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Duplicate request")))
                .with(as(applicant))).andExpect(status().is4xxClientError());
    }

    // ── tc_wd09: TA/DA ACKNOWLEDGED → withdrawal approval fails closed ────────

    @Test
    void tc_wd09_tadaAcknowledged_withdrawalApprovalFailsClosed() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRA03");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];
        long sanctionId = ids[1];

        // Simulate TA/DA acknowledgement via direct DB insert
        jdbc.update("""
                INSERT INTO ltc_tada_handoff
                  (sanction_id, application_id, employee_code, sanction_reference,
                   entitlement_type, handoff_status, idempotency_key)
                VALUES (?,?,?,?,'HOME_TOWN','ACKNOWLEDGED','WD-TADA-ACK-' || ?)
                ON CONFLICT (idempotency_key) DO UPDATE SET handoff_status='ACKNOWLEDGED'
                """,
                sanctionId, appId, applicant.getEmployeeCode(), "FAKE-REF-" + appId, appId);

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Want to cancel")))
                .with(as(applicant))).andExpect(status().isOk()); // request itself allowed

        // HR approve must be blocked (TA/DA claims exist)
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Approve")))
                .with(as(hrAdmin))).andExpect(status().is4xxClientError());
    }

    // ── tc_wd10: Authority conflict — HR_ADMIN applicant → HR_ADMIN_PERS approves ─

    @Test
    void tc_wd10_hrAdminApplicant_hrPersApproves_conflictRouting() throws Exception {
        // HR_ADMIN is the applicant → CONFLICT_HR_ADMIN routing → HR_ADMIN_PERS must approve
        Employee hrAdminApplicant = hrAdminEmployee("HRAPP01");
        // Also give USER role with SELF scope for portal access
        ApplicationUser u = userRepo.findByUsername("wd-" + hrAdminApplicant.getId()).orElseThrow();
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                u.getId(), "USER", "SELF", null);

        Employee hrPers = hrPersEmployee("HRPRS01");
        LtcEntitlementLedger ent = availableEntitlement(hrAdminApplicant);
        long[] ids = createSanctioned(hrAdminApplicant, ent);
        long appId = ids[0];

        // Verify conflict routing was set at submit
        String route = jdbc.queryForObject("SELECT scrutiny_route FROM ltc_applications WHERE id=?",
                String.class, appId);
        assertThat(route).isEqualTo("CONFLICT_HR_ADMIN");

        mvc.perform(post(portalPath(hrAdminApplicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Travel cancelled")))
                .with(as(hrAdminApplicant))).andExpect(status().isOk());

        // HR_ADMIN cannot approve their own withdrawal in CONFLICT_HR_ADMIN routing
        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Self-approve attempt")))
                .with(as(hrAdminApplicant))).andExpect(status().is4xxClientError());

        // HR_ADMIN_PERS approves → succeeds
        JsonNode result = body(mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Approved by HR_ADMIN_PERS")))
                .with(as(hrPers))).andExpect(status().isOk()));

        assertThat(result.get("status").asText()).isEqualTo("WITHDRAWN");
    }

    // ── tc_wd11: Withdrawal queue shows pending requests ──────────────────────

    @Test
    void tc_wd11_withdrawalQueue_showsPending() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRAQ01");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Pending test")))
                .with(as(applicant))).andExpect(status().isOk());

        JsonNode queue = body(mvc.perform(get(WORKBENCH_BASE + "/withdrawals/queue")
                .with(as(hrAdmin))).andExpect(status().isOk()));

        assertThat(queue.isArray()).isTrue();
        boolean found = false;
        for (JsonNode item : queue) {
            if (item.has("applicationId") && item.get("applicationId").asLong() == appId) {
                found = true;
                assertThat(item.get("status").asText()).isEqualTo("PENDING_APPROVAL");
                assertThat(item.get("postSanction").asBoolean()).isTrue();
                break;
            }
        }
        assertThat(found).withFailMessage("Pending withdrawal not in queue for appId=" + appId).isTrue();
    }

    // ── tc_wd12: Immutable sanction record preserved after withdrawal ─────────

    @Test
    void tc_wd12_immutableSanctionPreserved() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRIMS01");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctioned(applicant, ent);
        long appId = ids[0];
        long sanctionId = ids[1];

        String sanctionRef = jdbc.queryForObject(
                "SELECT sanction_reference FROM ltc_sanction_ledger WHERE id=?", String.class, sanctionId);

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Withdrawal")))
                .with(as(applicant))).andExpect(status().isOk());

        mvc.perform(post(WORKBENCH_BASE + "/applications/" + appId + "/withdrawal/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Approved")))
                .with(as(hrAdmin))).andExpect(status().isOk());

        // Sanction record must still exist and be unchanged
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ltc_sanction_ledger WHERE id=? AND sanction_reference=?",
                Long.class, sanctionId, sanctionRef);
        assertThat(count).isEqualTo(1L);
    }

    // ── tc_wd13: Application history records WITHDRAW_REQUEST action ──────────

    @Test
    void tc_wd13_applicationHistory_recordsWithdrawAction() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRHIST01");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "Pre-sanction withdrawal")))
                .with(as(applicant))).andExpect(status().isOk());

        JsonNode history = body(mvc.perform(get(WORKBENCH_BASE + "/applications/" + appId + "/history")
                .with(as(hrAdmin))).andExpect(status().isOk()));

        assertThat(history.isArray()).isTrue();
        boolean found = false;
        for (JsonNode entry : history) {
            if ("WITHDRAW_REQUEST".equals(entry.get("actionType").asText())) {
                found = true;
                break;
            }
        }
        assertThat(found).withFailMessage("WITHDRAW_REQUEST action not in history for appId=" + appId).isTrue();
    }

    // ── tc_wd14: Blank withdrawal reason → 4xx ────────────────────────────────

    @Test
    void tc_wd14_blankReason_rejected() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long appId = createAndSubmit(applicant, ent);

        mvc.perform(post(portalPath(applicant.getEmployeeCode()) + "/" + appId + "/withdraw")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("reason", "")))
                .with(as(applicant))).andExpect(status().is4xxClientError());
    }
}
