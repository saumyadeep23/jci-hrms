package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.EmployeeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P6 over HTTP with the REAL SecurityConfig, DB-backed RBAC/scope and GlobalExceptionHandler (disposable PostgreSQL 16 only). Covers: SYSTEM_ADMIN alone
 * and permissionless callers are denied; scope/BOLA on the subject employee; the verify endpoint derives the verifier from the token and ignores a client-supplied
 * one; and generic direct-CRUD endpoints answer 409 once their domain is VERIFIED_LOCKED while an unlocked employee is unaffected.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PimsDataVerificationHttpIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 300_000));
    private static final String ROLE = "IT_PIMS_HTTP_VERIFIER";
    private static final String BASE = "/api/v1/pims/data-verification/employees/";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmployeeService employeeService;
    @Autowired EmployeeRepository employees;
    @Autowired ApplicationUserRepository users;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired JdbcTemplate jdbc;

    private Department dept;
    private Designation designation;
    private static Long officeA, officeB;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("PH" + n, "P6 HTTP Dept " + n));
        designation = designations.save(new Designation("P6 HTTP Officer " + n));
        jdbc.update("INSERT INTO roles (code, description) VALUES (?, 'P6 HTTP IT verifier') ON CONFLICT (code) DO NOTHING", ROLE);
        for (String p : new String[]{"PIMS_DATA_VERIFY_VIEW", "PIMS_DATA_VERIFY_PREPARE", "PIMS_DATA_VERIFY_LOCK"}) {
            jdbc.update("INSERT INTO role_permissions (role_code, permission_code) VALUES (?, ?) ON CONFLICT DO NOTHING", ROLE, p);
        }
        if (officeA == null) {
            officeA = freshOffice();
            officeB = freshOffice();
        }
    }

    /** ro_master.ro_code is a two-digit code shared with other ITs (they use 30-98); the P6 ITs use 10-29 only and create their offices once per JVM. */
    private Long freshOffice() {
        for (int code = 10; code < 30; code++) {
            String c = String.format("%02d", code);
            if (jdbc.queryForObject("SELECT count(*) FROM ro_master WHERE ro_code = ? AND deleted_at IS NULL", Integer.class, c) == 0) {
                return jdbc.queryForObject("INSERT INTO ro_master (ro_code, ro_name, state, city_class, office_type) VALUES (?, ?, 'Delhi', 'X', 'REGIONAL_OFFICE') RETURNING id", Long.class, c, "P6 HTTP " + c);
            }
        }
        throw new IllegalStateException("No free two-digit ro_code in 10-29 for the P6 test offices");
    }

    private Employee employee(String tag, Long officeId) {
        int n = SEQ.incrementAndGet();
        String pan = "QW" + (char) ('A' + n % 26) + (char) ('A' + (n / 26) % 26) + (char) ('A' + (n / 676) % 26) + String.format("%04d", 1000 + n % 9000) + "K";
        EmployeeRequest request = new EmployeeRequest(Salutation.MR, tag + "First" + n, null, tag + "Last" + n, Gender.MALE, LocalDate.of(1992, 2, 2), MaritalStatus.SINGLE, null,
                "Indian", null, pan, null, null, null, tag.toLowerCase() + n + "." + System.nanoTime() + "@example.com", null, "9" + String.format("%09d", System.nanoTime() % 1_000_000_000L),
                null, LocalDate.of(2024, 1, 1), dept.getId(), designation.getId(), null, null, null, EmployeeStatus.ACTIVE, false, null, null, null, null, null, null, null, null, null, null, null);
        Long id = employeeService.create(request).id();
        jdbc.update("UPDATE employees SET ro_id = ? WHERE id = ?", officeId, id);
        return employees.findById(id).orElseThrow();
    }

    private Employee hr(String tag, String role, String scopeType, Long scopeValue) {
        Employee e = employee(tag, officeA);
        ApplicationUser u = users.save(new ApplicationUser(e, "p6-http-" + e.getId()));
        jdbc.update("INSERT INTO user_role_assignments (user_id, role_code, scope_type, scope_value) VALUES (?, ?, ?, ?)", u.getId(), role, scopeType, scopeValue);
        return e;
    }

    private RequestPostProcessor as(Employee e, String... authorities) {
        return jwt().jwt(j -> j.subject("p6-http-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(java.util.Arrays.stream(authorities).map(a -> (GrantedAuthority) new SimpleGrantedAuthority(a)).toList());
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    @Test void systemAdminAlone_andPermissionlessCallers_areDenied_overHttp() throws Exception {
        Employee subject = employee("Sub", officeA);
        Employee sysAdmin = hr("Sys", "SYSTEM_ADMIN", "ALL_JCI", null);
        Employee nobody = employee("Nobody", officeA);
        for (Employee caller : List.of(sysAdmin, nobody)) {
            mvc.perform(get(BASE + subject.getId()).with(as(caller, "ROLE_SYSTEM_ADMIN", "ROLE_SUPER_ADMIN", "ROLE_HR_ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(post(BASE + subject.getId() + "/domains/BANK/start").with(as(caller, "ROLE_SYSTEM_ADMIN", "ROLE_HR_ADMIN"))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/pims/data-verification/dashboard").with(as(sysAdmin, "ROLE_SYSTEM_ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + subject.getId())).andExpect(status().isUnauthorized());
    }

    @Test void outOfScopeHr_isDenied_inScopeHr_isAllowed_overHttp() throws Exception {
        Employee inA = employee("InA", officeA);
        Employee inB = employee("InB", officeB);
        Employee hrA = hr("HrA", ROLE, "OFFICE", officeA);
        mvc.perform(get(BASE + inA.getId()).with(as(hrA))).andExpect(status().isOk());
        mvc.perform(get(BASE + inB.getId()).with(as(hrA))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + inB.getId() + "/domains/BANK/start").with(as(hrA))).andExpect(status().isForbidden());
        Employee regionOnly = hr("HrReg", ROLE, "REGION", officeA);
        mvc.perform(get(BASE + inA.getId()).with(as(regionOnly))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/pims/data-verification/worklist").with(as(regionOnly))).andExpect(status().isForbidden());
    }

    @Test void verifyEndpoint_takesTheVerifierFromTheToken_andIgnoresClientSuppliedAuthority() throws Exception {
        Employee subject = employee("Sub", officeA);
        Employee attacker = employee("Fake", officeA);
        Employee verifier = hr("Ver", ROLE, "OFFICE", officeA);
        JsonNode started = body(mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/start").with(as(verifier))).andExpect(status().isOk()));
        long version = started.get("version").asLong();
        String forged = "{\"expectedVersion\":" + version + ",\"confirmed\":true,\"verifiedBy\":" + attacker.getId() + ",\"verifiedAt\":\"2001-01-01T00:00:00Z\",\"state\":\"VERIFIED_LOCKED\"}";
        JsonNode locked = body(mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/verify").with(as(verifier)).contentType(MediaType.APPLICATION_JSON).content(forged)).andExpect(status().isOk()));
        assertThat(locked.get("state").asText()).isEqualTo("VERIFIED_LOCKED");
        assertThat(locked.get("verifiedById").asLong()).isEqualTo(verifier.getId());
        assertThat(locked.get("verifiedAt").asText()).doesNotStartWith("2001");
        // Confirmation is mandatory, and the terminal state cannot be re-entered.
        mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/verify").with(as(verifier)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + version + ",\"confirmed\":false}")).andExpect(status().isBadRequest());
        mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/verify").with(as(verifier)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + version + ",\"confirmed\":true}")).andExpect(status().isConflict());
    }

    @Test void staleVerification_isAConflict_overHttp() throws Exception {
        Employee subject = employee("Sub", officeA);
        Employee verifier = hr("Ver", ROLE, "OFFICE", officeA);
        JsonNode started = body(mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/start").with(as(verifier))).andExpect(status().isOk()));
        long version = started.get("version").asLong();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/draft").with(as(verifier))
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":" + version + ",\"nilDeclared\":false,\"remarks\":\"edit\"}")).andExpect(status().isOk());
        mvc.perform(post(BASE + subject.getId() + "/domains/PERSONAL_BIODATA/verify").with(as(verifier)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedVersion\":" + version + ",\"confirmed\":true}")).andExpect(status().isConflict());
    }

    @Test void genericCrudEndpoints_answer409_onceTheirDomainIsVerifiedLocked_butNotForAnUnlockedEmployee() throws Exception {
        Employee locked = employee("Locked", officeA);
        Employee open = employee("Open", officeA);
        for (String domain : List.of("QUALIFICATION", "PAST_SERVICE", "FAMILY_NOMINEE")) {
            jdbc.update("INSERT INTO pims_domain_verifications (employee_id, domain, state, started_by, verified_by, verified_at) VALUES (?, ?, 'VERIFIED_LOCKED', ?, ?, now())",
                    locked.getId(), domain, locked.getId(), locked.getId());
        }
        RequestPostProcessor hrAdmin = as(employee("Adm", officeA), "ROLE_HR_ADMIN");
        for (String path : List.of("/qualifications/1", "/past-service-records/1", "/nominees/1", "/dependents/1")) {
            mvc.perform(delete("/api/employees/" + locked.getId() + path).with(hrAdmin)).andExpect(status().isConflict());
            int code = mvc.perform(delete("/api/employees/" + open.getId() + path).with(hrAdmin)).andReturn().getResponse().getStatus();
            assertThat(code).as("unlocked employee must pass the guard on " + path).isNotEqualTo(409);
        }
    }

    @Test void employeeDiscrepancyEndpoint_needsNoHrPermission_andSubjectIsTheCaller() throws Exception {
        Employee employee = employee("Emp", officeA);
        Employee other = employee("Other", officeA);
        JsonNode created = body(mvc.perform(post("/api/v1/pims/ess/discrepancies").with(as(employee)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fieldCode\":\"dateOfBirth\",\"description\":\"Recorded date of birth is wrong\",\"employeeId\":" + other.getId() + "}")).andExpect(status().isCreated()));
        assertThat(created.get("employeeId").asLong()).isEqualTo(employee.getId());
        mvc.perform(post("/api/v1/pims/ess/discrepancies").with(as(employee)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fieldCode\":\"dateOfBirth\",\"description\":\"Aadhaar 1234 5678 9012\"}")).andExpect(status().isBadRequest());
        assertThat(body(mvc.perform(get("/api/v1/pims/ess/discrepancies").with(as(other))).andExpect(status().isOk())).size()).isZero();
    }

    @Test void governanceMatrix_isReadableByAnyAuthenticatedUser() throws Exception {
        JsonNode matrix = body(mvc.perform(get("/api/v1/pims/governance/routes").with(as(employee("Any", officeA)))).andExpect(status().isOk()));
        assertThat(matrix.get("matrixStatus").asText()).isEqualTo("PROVISIONAL_PENDING_JCI_CONFIRMATION");
        assertThat(matrix.get("fields").size()).isGreaterThan(20);
    }
}
