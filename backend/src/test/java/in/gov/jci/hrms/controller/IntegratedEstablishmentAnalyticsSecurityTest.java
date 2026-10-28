package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Release 14 — HTTP RBAC for integrated establishment analytics.
 * Uses real Spring SecurityConfig + DB-backed RBAC (no mocked authorization).
 * Disposable Testcontainers PostgreSQL; never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IntegratedEstablishmentAnalyticsSecurityTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 700_000);
    private static final String ENDPOINT = "/api/v1/establishment/analytics";
    private static final String IT_ROLE = "IEA_ANALYTICS_SEC_IT";

    @Autowired MockMvc mvc;
    @Autowired EmployeeRepository employees;
    @Autowired ApplicationUserRepository users;
    @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired RegionalOfficeRepository regionalOffices;
    @Autowired JdbcTemplate jdbc;

    private final List<Long> grants = new ArrayList<>();
    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("IEA-S" + n, "IEA Security Dept " + n));
        desig = designations.save(new Designation("IEA Sec Officer " + n));

        // Register a disposable role with POST_MASTER_VIEW permission
        jdbc.update("INSERT INTO roles (code, description) VALUES (?, ?) ON CONFLICT (code) DO NOTHING",
                IT_ROLE, "IEA analytics security IT role");
        jdbc.update("INSERT INTO role_permissions (role_code, permission_code) VALUES (?, ?) ON CONFLICT DO NOTHING",
                IT_ROLE, "POST_MASTER_VIEW");
    }

    @AfterEach
    void cleanUp() {
        grants.forEach(id ->
                roleAssignments.findById(id).ifPresent(a -> {
                    if (a.getRevokedAt() == null) {
                        a.revoke(null, "IEA security IT cleanup");
                        roleAssignments.save(a);
                    }
                }));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Gate 5: Persisted HTTP RBAC
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    void authorisedAccess() throws Exception {
        Employee authorised = freshEmployee("AUTH");
        grantRole(authorised, IT_ROLE, ScopeType.ALL_JCI);

        mvc.perform(get(ENDPOINT).with(jwtFor(authorised)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessDate").exists())
                .andExpect(jsonPath("$.stock").exists())
                .andExpect(jsonPath("$.recruitment").exists())
                .andExpect(jsonPath("$.promotions").exists())
                .andExpect(jsonPath("$.separations").exists());
    }

    @Test
    void unauthenticated401() throws Exception {
        mvc.perform(get(ENDPOINT))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPermission403() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        // User has a valid JWT and DB user but NO POST_MASTER_VIEW permission
        // (no role assignment created)

        mvc.perform(get(ENDPOINT).with(jwtFor(noAccess)))
                .andExpect(status().isForbidden());
    }

    @Test
    void jwtClaimBypass403() throws Exception {
        Employee bypasser = freshEmployee("BYPASS");
        // No DB role assignment; token carries fraudulent ROLE_HR_ADMIN claim
        // DB check should still deny because no DB user_role_assignments row exists with POST_MASTER_VIEW

        mvc.perform(get(ENDPOINT).with(
                jwt().jwt(j -> j.subject("iea-bypass-" + bypasser.getId())
                        .claim("employee_id", bypasser.getId()))
                        .authorities((GrantedAuthority) new SimpleGrantedAuthority("ROLE_HR_ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void hoScopeAllowed_selfScopeDenied() throws Exception {
        // Office-access scope enforcement (V270): an HO-scoped assignment now requires the grantee's
        // OWN posting to resolve to a Head Office row (defence-in-depth trigger, independent of
        // hasPostManagementPermission's own unchanged org-wide HO/ALL_JCI semantics - see
        // RbacSecurity.hasPostManagementPermission's javadoc).
        Employee hoUser = freshEmployee("HOSCOPE");
        RegionalOffice ho = regionalOffices.save(new RegionalOffice(String.format("%02d", 90 + SEQ.incrementAndGet() % 10), "IEA HO " + hoUser.getId(), "State", CityClass.X, true));
        ho.setOfficeType(OfficeType.HEAD_OFFICE);
        regionalOffices.save(ho);
        hoUser.setRegionalOffice(ho);
        hoUser = employees.save(hoUser);
        grantRole(hoUser, IT_ROLE, ScopeType.HO);

        Employee selfUser = freshEmployee("SELFSCOPE");
        grantRole(selfUser, IT_ROLE, ScopeType.SELF);

        // HO scope covers organisation-wide post management
        mvc.perform(get(ENDPOINT).with(jwtFor(hoUser)))
                .andExpect(status().isOk());

        // SELF scope is insufficient for establishment analytics (post-management is org-wide)
        mvc.perform(get(ENDPOINT).with(jwtFor(selfUser)))
                .andExpect(status().isForbidden());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        // Insert via JDBC with unique CPF/PAN to avoid conflicts with other test classes
        // (compact Employee constructor hardcodes CPF00001 which conflicts in non-transactional tests)
        String cpf = "CPFIEA" + String.format("%06d", n);
        String pan = "ZIEA" + (char)('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Long id = jdbc.queryForObject(
                "INSERT INTO employees (employee_code,first_name,last_name,personal_email,date_of_joining," +
                "department_id,designation_id,salutation,gender,date_of_birth,marital_status,nationality,pan_number," +
                "cpf_ac_no,phone,official_mobile,status) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,
                "IEA-SEC-" + tag + "-" + n, "Test", "Sec" + n, "ieasec" + n + "@test.example",
                Date.valueOf(LocalDate.of(2020, 1, 1)), dept.getId(), desig.getId(),
                "Mr.", "MALE", Date.valueOf(LocalDate.of(1990, 1, 1)), "SINGLE", "Indian",
                pan, cpf, "9" + String.format("%09d", n), "9" + String.format("%09d", n), "ACTIVE");
        return employees.findById(id).orElseThrow();
    }

    private void grantRole(Employee e, String roleCode, ScopeType scopeType) {
        ApplicationUser u = users.save(new ApplicationUser(e, "iea-sec-" + roleCode.toLowerCase() + "-" + e.getId()));
        Long grantId = roleAssignments.save(new UserRoleAssignment(u, roleCode, scopeType, null, null)).getId();
        grants.add(grantId);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor jwtFor(Employee e) {
        return jwt().jwt(j -> j.subject("iea-sec-" + e.getId()).claim("employee_id", e.getId()));
    }
}
