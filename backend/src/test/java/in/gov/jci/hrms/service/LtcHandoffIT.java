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
import in.gov.jci.hrms.entity.LtcHandoffStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import in.gov.jci.hrms.repository.LtcServiceBookHandoffRepository;
import in.gov.jci.hrms.repository.LtcTadaHandoffRepository;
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
import org.springframework.transaction.support.TransactionTemplate;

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
 * LTC-8 Post-Sanction Handoff integration tests.
 * NOT @Transactional at class level — handoffs require real commits.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LtcHandoffIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 900_000);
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
    @Autowired LtcHandoffService handoffService;
    @Autowired LtcApplicationRepository applicationRepo;
    @Autowired LtcSanctionLedgerRepository sanctionLedgerRepo;
    @Autowired LtcServiceBookHandoffRepository serviceBookHandoffRepo;
    @Autowired LtcTadaHandoffRepository tadaHandoffRepo;
    @Autowired EmployeeServiceBookRepository serviceBookRepo;
    @Autowired EmployeeAddressRepository addressRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate txTemplate;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept  = deptRepo.save(new Department("LTCHF-D" + n, "LTC HF Dept " + n));
        desig = designationRepo.save(new Designation("LTCHF Officer " + n));
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_APPLICATION_VIEW");
    }

    // ── DB isolation proof ─────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── Fixtures ───────────────────────────────────────────────────────────────

    private Employee freshEmployee(String prefix) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("HF-" + n, "Test" + n, "HFUser",
                n + prefix + "@hf.test", LocalDate.of(1988, 7, 10), dept, desig);
        e.setPanNumber("HFPAN" + String.format("%04d", n % 10000) + "H");
        e.setCpfAcNo("CPF-HF-" + n);
        return employeeRepo.save(e);
    }

    private Employee selfServiceEmployee() {
        Employee e = freshEmployee("EMP");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "hf-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        return e;
    }

    private Employee hrAdminEmployee(String tag) {
        Employee e = freshEmployee(tag);
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "hf-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN", "ALL_JCI", null);
        return e;
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        addressRepo.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "2 Test Road", "Ranchi", "Ranchi", "JH", "834001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("hf-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /**
     * Creates a sanctioned application and its LTC-8 handoffs:
     * 1. Submit application (reserves entitlement)
     * 2. sanctionAndConsume() directly (bypasses TA/DA fail-closed)
     * 3. Update application to SANCTIONED via JDBC
     * 4. createHandoffs() via TransactionTemplate (ensures entities loaded in same session)
     *
     * Returns [appId, sanctionId].
     */
    private long[] createSanctionedWithHandoffs(Employee applicant, LtcEntitlementLedger ent) throws Exception {
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Ranchi");
        m.put("remarks", "HF IT test");
        JsonNode draft = body(mvc.perform(post(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode() + "/applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();
        mvc.perform(post(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode()
                + "/applications/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());
        applicationService.setClock(Clock.system(IST));

        LtcSanctionCommand cmd = new LtcSanctionCommand(
                ent.getId(), "HF-SANC-" + appId + "-" + UUID.randomUUID(),
                "New Delhi", "Ranchi",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10),
                1, null, null, null, null,
                null, "Director", null, "JS");
        LtcSanctionResponse sanction = sanctionService.sanctionAndConsume(cmd);
        jdbc.update("UPDATE ltc_applications SET status='SANCTIONED', sanction_id=? WHERE id=?",
                sanction.id(), appId);

        // Load entities inside a transaction so lazy associations are accessible in createHandoffs()
        final long appIdFinal = appId;
        final long sanctionIdFinal = sanction.id();
        txTemplate.execute(status -> {
            var app = applicationRepo.findById(appIdFinal).orElseThrow();
            var sl  = sanctionLedgerRepo.findById(sanctionIdFinal).orElseThrow();
            handoffService.createHandoffs(app, sl);
            return null;
        });

        return new long[]{appId, sanction.id()};
    }

    // ── tc_hf01: Sanction creates Service Book handoff (DONE) + SB entry ──────

    @Test
    void tc_hf01_createHandoffs_serviceBook_done_entryCreated() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        var sbHandoff = serviceBookHandoffRepo.findByApplication_Id(appId).orElse(null);
        assertThat(sbHandoff).isNotNull();
        assertThat(sbHandoff.getHandoffStatus()).isEqualTo(LtcHandoffStatus.DONE);
        assertThat(sbHandoff.getServiceBookEvent()).isNotNull();

        var sbEntries = serviceBookRepo.findByEmployeeIdOrderByEventDateAscIdAsc(applicant.getId());
        boolean found = sbEntries.stream().anyMatch(e -> "LTC_SANCTIONED".equals(e.getEventType()));
        assertThat(found).withFailMessage("LTC_SANCTIONED entry not in service book for employee " + applicant.getId()).isTrue();
    }

    // ── tc_hf02: Sanction creates TA/DA handoff (PENDING) with correct data ───

    @Test
    void tc_hf02_createHandoffs_tada_pending_correctData() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        var tadaHandoff = tadaHandoffRepo.findByApplication_Id(appId).orElse(null);
        assertThat(tadaHandoff).isNotNull();
        assertThat(tadaHandoff.getHandoffStatus()).isEqualTo(LtcHandoffStatus.PENDING);
        assertThat(tadaHandoff.getSanctionReference()).isNotBlank();
        assertThat(tadaHandoff.getJourneyFrom()).isEqualTo("New Delhi");
        assertThat(tadaHandoff.getJourneyTo()).isEqualTo("Ranchi");
        assertThat(tadaHandoff.getEmployeeCode()).isEqualTo(applicant.getEmployeeCode());
    }

    // ── tc_hf03: createHandoffs idempotency — repeated calls are no-ops ───────

    @Test
    void tc_hf03_createHandoffs_idempotent() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];
        long sanctionId = ids[1];

        // Call createHandoffs two more times — must be no-op
        txTemplate.execute(txStatus -> {
            var app = applicationRepo.findById(appId).orElseThrow();
            var sl  = sanctionLedgerRepo.findById(sanctionId).orElseThrow();
            handoffService.createHandoffs(app, sl);
            handoffService.createHandoffs(app, sl);
            return null;
        });

        long sbCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ltc_service_book_handoff WHERE application_id=?", Long.class, appId);
        long tadaCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ltc_tada_handoff WHERE application_id=?", Long.class, appId);
        assertThat(sbCount).isEqualTo(1L);
        assertThat(tadaCount).isEqualTo(1L);

        // Only one LTC_SANCTIONED service book entry
        long ltcEntries = serviceBookRepo.findByEmployeeIdOrderByEventDateAscIdAsc(applicant.getId())
                .stream().filter(e -> "LTC_SANCTIONED".equals(e.getEventType())).count();
        assertThat(ltcEntries).isEqualTo(1L);
    }

    // ── tc_hf04: requestCancellation sets CANCELLATION_REQUESTED ─────────────

    @Test
    void tc_hf04_requestCancellation_setsCancellationRequested() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        boolean result = handoffService.requestCancellation(appId);
        assertThat(result).isTrue();

        var tadaHandoff = tadaHandoffRepo.findByApplication_Id(appId).orElseThrow();
        assertThat(tadaHandoff.getCancellationStatus()).isEqualTo("CANCELLATION_REQUESTED");
    }

    // ── tc_hf05: requestCancellation blocked when ACKNOWLEDGED ────────────────

    @Test
    void tc_hf05_requestCancellation_blockedWhenAcknowledged() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        jdbc.update("UPDATE ltc_tada_handoff SET handoff_status='ACKNOWLEDGED' WHERE application_id=?", appId);

        boolean result = handoffService.requestCancellation(appId);
        assertThat(result).isFalse();
    }

    // ── tc_hf06: isTadaAcknowledged false initially ───────────────────────────

    @Test
    void tc_hf06_isTadaAcknowledged_falseInitially() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        assertThat(handoffService.isTadaAcknowledged(appId)).isFalse();
    }

    // ── tc_hf07: isTadaAcknowledged true after ACKNOWLEDGED ──────────────────

    @Test
    void tc_hf07_isTadaAcknowledged_trueAfterAcknowledged() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        jdbc.update("UPDATE ltc_tada_handoff SET handoff_status='ACKNOWLEDGED' WHERE application_id=?", appId);

        assertThat(handoffService.isTadaAcknowledged(appId)).isTrue();
    }

    // ── tc_hf08: No handoff for non-sanctioned application ───────────────────

    @Test
    void tc_hf08_noHandoff_forNonSanctionedApplication() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);

        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Ranchi");
        m.put("remarks", "Submitted only");
        JsonNode draft = body(mvc.perform(post(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode() + "/applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(as(applicant)))
                .andExpect(status().isOk()));
        long appId = draft.get("id").asLong();
        mvc.perform(post(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode()
                + "/applications/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString()).with(as(applicant)))
                .andExpect(status().isOk());
        applicationService.setClock(Clock.system(IST));

        assertThat(serviceBookHandoffRepo.findByApplication_Id(appId)).isEmpty();
        assertThat(tadaHandoffRepo.findByApplication_Id(appId)).isEmpty();
        assertThat(handoffService.isTadaAcknowledged(appId)).isFalse();
    }

    // ── tc_hf09: Workbench handoff status API returns correct data ────────────

    @Test
    void tc_hf09_handoffStatusApi_returnsCorrectData() throws Exception {
        Employee applicant = selfServiceEmployee();
        Employee hrAdmin = hrAdminEmployee("HRHF01");
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        JsonNode handoffStatus = body(mvc.perform(get(WORKBENCH_BASE + "/applications/" + appId + "/handoff-status")
                .with(as(hrAdmin))).andExpect(status().isOk()));

        assertThat(handoffStatus.has("serviceBook")).isTrue();
        assertThat(handoffStatus.has("tada")).isTrue();
        assertThat(handoffStatus.get("serviceBook").get("status").asText()).isEqualTo("DONE");
        assertThat(handoffStatus.get("tada").get("status").asText()).isEqualTo("PENDING");
    }

    // ── tc_hf10: Employee portal handoff status accessible by owner ───────────

    @Test
    void tc_hf10_portalHandoffStatus_accessibleByOwner() throws Exception {
        Employee applicant = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(applicant);
        long[] ids = createSanctionedWithHandoffs(applicant, ent);
        long appId = ids[0];

        JsonNode portalStatus = body(mvc.perform(get(PORTAL_BASE + "/employee/" + applicant.getEmployeeCode()
                + "/applications/" + appId + "/handoff-status")
                .with(as(applicant))).andExpect(status().isOk()));

        assertThat(portalStatus.has("serviceBook")).isTrue();
        assertThat(portalStatus.get("serviceBook").get("status").asText()).isEqualTo("DONE");
    }
}
