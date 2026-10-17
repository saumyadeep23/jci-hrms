package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.LtcAuditEntry;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-9 Audit Trail integration tests.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LtcAuditIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 850_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);
    private static final String PORTAL_BASE = "/api/v1/ltc/portal";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired LtcAuditService auditService;
    @Autowired EmployeeRepository employeeRepo;
    @Autowired ApplicationUserRepository userRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository designationRepo;
    @Autowired LtcEntitlementLedgerRepository entitlementRepo;
    @Autowired LtcEntitlementService entitlementService;
    @Autowired LtcApplicationService applicationService;
    @Autowired EmployeeAddressRepository addressRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment env;

    private Department dept;
    private Designation desig;
    private Employee hrEmployee;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = deptRepo.save(new Department("AUD-D" + n, "Audit Dept " + n));
        desig = designationRepo.save(new Designation("Audit Officer " + n));

        Employee e = new Employee("AUD-HR-" + n, "HRUser" + n, "Admin",
                n + "aud@test.test", LocalDate.of(1975, 1, 1), dept, desig);
        e.setPanNumber("AUDAN" + String.format("%04d", n % 10000) + "A");
        e.setCpfAcNo("CPF-AUD-HR-" + n);
        hrEmployee = employeeRepo.save(e);

        ApplicationUser u = userRepo.save(new ApplicationUser(hrEmployee, "aud-" + n));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN", "ALL_JCI", null);
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_AUDIT_VIEW");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("AUD-" + n, "Test" + n, tag,
                n + tag + "@aud.test", LocalDate.of(1995, 6, 15), dept, desig);
        e.setPanNumber("ADPAN" + String.format("%04d", n % 10000) + "D");
        e.setCpfAcNo("CPF-AUD-" + n);
        return employeeRepo.save(e);
    }

    private Employee selfServiceEmployee() {
        Employee e = freshEmployee("EMP");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "aud-emp-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        return e;
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        addressRepo.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "7 Audit Road", "Bhopal", "Bhopal", "MP", "462001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asEmployee(Employee e) {
        return jwt().jwt(j -> j.subject("aud-emp-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asHr() {
        return jwt().jwt(j -> j.subject("aud-" + hrEmployee.getId()).claim("employee_id", hrEmployee.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    private long createDraftApplication(Employee emp) throws Exception {
        LtcEntitlementLedger ent = availableEntitlement(emp);
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Bhopal");
        m.put("remarks", "Audit IT test");
        String body = mvc.perform(post(PORTAL_BASE + "/employee/" + emp.getEmployeeCode() + "/applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(asEmployee(emp)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        applicationService.setClock(Clock.system(IST));
        return json.readTree(body).get("id").asLong();
    }

    // ── DB isolation ───────────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── tc_aud01: DRAFT application audit has CREATE entry ────────────────────

    @Test
    void tc_aud01_draftHasCreateEntry() throws Exception {
        Employee emp = selfServiceEmployee();
        long appId = createDraftApplication(emp);

        List<LtcAuditEntry> trail = auditService.getAuditTrail(appId);

        assertThat(trail).isNotEmpty();
        assertThat(trail.get(0).getEventType()).isEqualTo("CREATE");
        assertThat(trail.get(0).getSource()).isEqualTo("APPLICATION_ACTION");
        assertThat(trail.get(0).getActorEmployeeCode()).isEqualTo(emp.getEmployeeCode());
    }

    // ── tc_aud02: submitted application audit has SUBMIT entry ───────────────

    @Test
    void tc_aud02_submittedHasSubmitEntry() throws Exception {
        Employee emp = selfServiceEmployee();
        long appId = createDraftApplication(emp);

        mvc.perform(post(PORTAL_BASE + "/employee/" + emp.getEmployeeCode()
                + "/applications/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .with(asEmployee(emp)))
                .andExpect(status().isOk());

        List<LtcAuditEntry> trail = auditService.getAuditTrail(appId);

        assertThat(trail.stream().anyMatch(e -> "SUBMIT".equals(e.getEventType()))).isTrue();
    }

    // ── tc_aud03: audit entries are chronologically ordered ───────────────────

    @Test
    void tc_aud03_chronologicalOrder() throws Exception {
        Employee emp = selfServiceEmployee();
        long appId = createDraftApplication(emp);

        mvc.perform(post(PORTAL_BASE + "/employee/" + emp.getEmployeeCode()
                + "/applications/" + appId + "/submit")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .with(asEmployee(emp)))
                .andExpect(status().isOk());

        List<LtcAuditEntry> trail = auditService.getAuditTrail(appId);

        for (int i = 1; i < trail.size(); i++) {
            assertThat(trail.get(i).getEventAt())
                    .isAfterOrEqualTo(trail.get(i - 1).getEventAt());
        }
    }

    // ── tc_aud04: non-existent application → exception ────────────────────────

    @Test
    void tc_aud04_nonExistentApplicationThrows() {
        assertThatThrownBy(() -> auditService.getAuditTrail(999999999L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not found");
    }

    // ── tc_aud05: HTTP audit endpoint returns list ────────────────────────────

    @Test
    void tc_aud05_httpEndpointReturnsList() throws Exception {
        Employee emp = selfServiceEmployee();
        long appId = createDraftApplication(emp);

        mvc.perform(get("/api/v1/ltc/audit/" + appId).with(asHr()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].eventType").value("CREATE"));
    }

    // ── tc_aud06: missing permission → 403 ────────────────────────────────────

    @Test
    void tc_aud06_missingPermissionForbidden() throws Exception {
        mvc.perform(get("/api/v1/ltc/audit/1")
                .with(jwt().jwt(j -> j.subject("nobody"))))
                .andExpect(status().isForbidden());
    }
}
