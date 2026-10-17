package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.transaction.annotation.Transactional;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * LTC-9 Register integration tests.
 * Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LtcRegisterIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 750_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);
    private static final String PORTAL_BASE = "/api/v1/ltc/portal";
    private static final String REGISTER_BASE = "/api/v1/ltc/register";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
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

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = deptRepo.save(new Department("REG-D" + n, "Reg Dept " + n));
        desig = designationRepo.save(new Designation("Reg Officer " + n));
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "USER", "LTC_APPLICATION_SUBMIT");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_REGISTER_VIEW");
        jdbc.update("INSERT INTO role_permissions(role_code,permission_code) VALUES(?,?) ON CONFLICT DO NOTHING",
                "HR_ADMIN", "LTC_APPLICATION_VIEW");
    }

    // ── DB isolation ───────────────────────────────────────────────────────────

    @Test
    void dbIsTestContainer() {
        assertThat(env.getProperty("spring.datasource.url", "")).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("REG-" + n, "Test" + n, tag,
                n + tag + "@reg.test", LocalDate.of(1990, 1, 1), dept, desig);
        e.setPanNumber("RGPAN" + String.format("%04d", n % 10000) + "R");
        e.setCpfAcNo("CPF-REG-" + n);
        return employeeRepo.save(e);
    }

    private Employee selfServiceEmployee() {
        Employee e = freshEmployee("EMP");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "reg-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "USER", "SELF", null);
        return e;
    }

    private Employee hrAdminEmployee() {
        Employee e = freshEmployee("HR");
        ApplicationUser u = userRepo.save(new ApplicationUser(e, "reg-hr-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments(user_id,role_code,scope_type,scope_value) VALUES(?,?,?,?)",
                u.getId(), "HR_ADMIN", "ALL_JCI", null);
        return e;
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        addressRepo.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "5 Test Road", "Patna", "Patna", "BR", "800001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepo.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement"));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asEmployee(Employee e) {
        return jwt().jwt(j -> j.subject("reg-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asHrAdmin(Employee e) {
        return jwt().jwt(j -> j.subject("reg-hr-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN")));
    }

    private long submitDraftApplication(Employee emp, LtcEntitlementLedger ent) throws Exception {
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("entitlementId", ent.getId());
        m.put("journeyFrom", "New Delhi");
        m.put("journeyTo", "Patna");
        m.put("remarks", "Register IT test");
        String body = mvc.perform(post(PORTAL_BASE + "/employee/" + emp.getEmployeeCode() + "/applications")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(m)).with(asEmployee(emp)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        applicationService.setClock(Clock.system(IST));
        return json.readTree(body).get("id").asLong();
    }

    // ── tc_reg01: register returns 200 page structure ─────────────────────────

    @Test
    void tc_reg01_registerReturnsPage() throws Exception {
        Employee hr = hrAdminEmployee();
        mvc.perform(get(REGISTER_BASE).param("page", "0").param("size", "10").with(asHrAdmin(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").isNumber());
    }

    // ── tc_reg02: filter by employee code ─────────────────────────────────────

    @Test
    void tc_reg02_filterByEmployeeCode() throws Exception {
        Employee emp = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);
        submitDraftApplication(emp, ent);

        Employee hr = hrAdminEmployee();
        String resp = mvc.perform(get(REGISTER_BASE)
                .param("employeeCode", emp.getEmployeeCode())
                .with(asHrAdmin(hr)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode node = json.readTree(resp);
        assertThat(node.get("totalElements").asLong()).isGreaterThanOrEqualTo(1);
        // All returned entries must match the employee code filter
        for (JsonNode entry : node.get("content")) {
            assertThat(entry.get("employeeCode").asText().toLowerCase())
                    .contains(emp.getEmployeeCode().toLowerCase());
        }
    }

    // ── tc_reg03: filter by status ────────────────────────────────────────────

    @Test
    void tc_reg03_filterByStatus() throws Exception {
        Employee emp = selfServiceEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);
        submitDraftApplication(emp, ent);

        Employee hr = hrAdminEmployee();
        mvc.perform(get(REGISTER_BASE)
                .param("status", "DRAFT")
                .with(asHrAdmin(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    // ── tc_reg04: pagination respected ────────────────────────────────────────

    @Test
    void tc_reg04_paginationRespected() throws Exception {
        Employee hr = hrAdminEmployee();
        mvc.perform(get(REGISTER_BASE).param("page", "0").param("size", "1").with(asHrAdmin(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1));
    }

    // ── tc_reg05: export CSV returns correct content-type ─────────────────────

    @Test
    void tc_reg05_exportCsvContentType() throws Exception {
        Employee hr = hrAdminEmployee();
        mvc.perform(get(REGISTER_BASE + "/export").with(asHrAdmin(hr)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.parseMediaType("text/csv")));
    }

    // ── tc_reg06: missing permission → 403 ────────────────────────────────────

    @Test
    void tc_reg06_missingPermissionForbidden() throws Exception {
        mvc.perform(get(REGISTER_BASE)
                .with(jwt().jwt(j -> j.subject("nobody"))))
                .andExpect(status().isForbidden());
    }
}
