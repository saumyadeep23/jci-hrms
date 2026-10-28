package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.LeavePolicyFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Office-access scope enforcement (V270 / VAPT VRA-H1) for the Employee Directory list/detail
 * endpoints and the PAN-unmask grant, over HTTP with the real SecurityConfig and DB-backed RBAC.
 * Fixture: one HO, RO-North (with one subordinate office), RO-South - all synthetic.
 *
 * <p>Deliberately uses HR_ADMIN_BILL/HR_MAKER_BILL (never in POST_MANAGEMENT_ROLES) for the
 * OFFICE/REGION/HO scope matrix, and HR_ADMIN only at ALL_JCI for the PAN-unmask check - avoiding a
 * separate, pre-existing V141 (ura_post_management_scope_guard) constraint unrelated to this change
 * that already forbids granting HR_ADMIN/HR_ADMIN_PERS at OFFICE/REGION/SELF scope.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EmployeeDirectoryOfficeScopeSecurityIT extends LeavePolicyFixture {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ApplicationUserRepository users;
    @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired RegionalOfficeRepository offices;

    private final List<Long> grants = new ArrayList<>();
    /** ro_master.ro_code is a two-digit code; a plain, non-wrapping counter in the 01-29 range keeps
     * this file's synthetic offices disjoint from the 30s/60s/80s-90s ranges other security ITs use,
     * since Spring Boot Test typically reuses one Testcontainers Postgres across the whole test run. */
    private static final AtomicInteger OFFICE = new AtomicInteger(0);
    private static String officeCode() { return String.format("%02d", 1 + OFFICE.getAndIncrement() % 69); }

    private RegionalOffice ho, roNorth, subNorth, roSouth;
    private Employee empHo, empNorth, empSub, empSouth;
    private Employee allJci, officeNorth, regionNorth, hoCaller, noPermission, piiAllJci;

    @BeforeEach void setUp() {
        ho = new RegionalOffice(officeCode(), "EDS HO " + seq, "State", CityClass.X, true);
        ho.setOfficeType(OfficeType.HEAD_OFFICE); ho = offices.save(ho);
        roNorth = offices.save(new RegionalOffice(officeCode(), "EDS RO North " + seq, "State", CityClass.X, true));
        roSouth = offices.save(new RegionalOffice(officeCode(), "EDS RO South " + seq, "State", CityClass.X, true));
        subNorth = new RegionalOffice(officeCode(), "EDS Sub North " + seq, "State", CityClass.X, true);
        subNorth.setOfficeType(OfficeType.SUBORDINATE_OFFICE); subNorth.setParentRoId(roNorth.getId()); subNorth = offices.save(subNorth);

        empHo = at(regular("EH", Gender.MALE), ho);
        empNorth = at(regular("EN", Gender.FEMALE), roNorth);
        empSub = at(regular("ES", Gender.MALE), subNorth);
        empSouth = at(regular("EU", Gender.FEMALE), roSouth);

        allJci = regular("CA", Gender.MALE); grant(allJci, "HR_ADMIN_BILL", ScopeType.ALL_JCI, null);
        officeNorth = at(regular("CO", Gender.FEMALE), roNorth); grant(officeNorth, "HR_MAKER_BILL", ScopeType.OFFICE, null);
        regionNorth = at(regular("CR", Gender.MALE), roNorth); grant(regionNorth, "HR_ADMIN_BILL", ScopeType.REGION, null);
        hoCaller = at(regular("CH", Gender.FEMALE), ho); grant(hoCaller, "HR_MAKER_BILL", ScopeType.HO, null);
        noPermission = regular("CN", Gender.MALE); grant(noPermission, "USER", ScopeType.ALL_JCI, null);
        piiAllJci = regular("CP", Gender.FEMALE); grant(piiAllJci, "HR_ADMIN", ScopeType.ALL_JCI, null);
    }

    @AfterEach void cleanUp() {
        grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> {
            if (a.getRevokedAt() == null) { a.revoke(null, "employee directory scope IT cleanup"); roleAssignments.save(a); }
        }));
    }

    private Employee at(Employee e, RegionalOffice office) { e.setRegionalOffice(office); return employees.save(e); }

    private void grant(Employee e, String role, ScopeType scope, Long scopeValue) {
        ApplicationUser u = users.findByEmployee_Id(e.getId()).orElseGet(() -> users.save(new ApplicationUser(e, "eds-" + seq + "-" + e.getId())));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, scope, scopeValue, null)).getId());
    }

    private RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("eds-" + e.getId()).claim("employee_id", e.getId())).authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private Set<Long> listIds(Employee caller, Long roId) throws Exception {
        // Other test methods in this class accumulate employees non-transactionally across the whole
        // run (no per-method rollback) - an explicit large page size keeps this class's own fixture
        // employees from falling off the default-15-row first page, sorted by employeeCode.
        var req = get("/api/employees").with(as(caller)).param("status", "ALL").param("size", "500");
        if (roId != null) req = req.param("roId", String.valueOf(roId));
        JsonNode content = json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("content");
        Set<Long> ids = new java.util.HashSet<>();
        for (JsonNode row : content) ids.add(row.get("id").asLong());
        return ids;
    }

    // ---- Employee Directory list: ALL_JCI / OFFICE / REGION / HO ---------------------------------------------

    @Test void allJci_seesEveryOffice() throws Exception {
        Set<Long> ids = listIds(allJci, null);
        assertThat(ids).contains(empHo.getId(), empNorth.getId(), empSub.getId(), empSouth.getId());
    }

    @Test void office_seesOnlyItsExactOffice() throws Exception {
        Set<Long> ids = listIds(officeNorth, null);
        assertThat(ids).contains(empNorth.getId()).doesNotContain(empSub.getId(), empSouth.getId(), empHo.getId());
    }

    @Test void region_seesTheRoAndItsSubordinateOffice_notTheOtherRegionOrHo() throws Exception {
        Set<Long> ids = listIds(regionNorth, null);
        assertThat(ids).contains(empNorth.getId(), empSub.getId()).doesNotContain(empSouth.getId(), empHo.getId());
    }

    @Test void ho_seesOnlyHeadOfficeEmployees() throws Exception {
        Set<Long> ids = listIds(hoCaller, null);
        assertThat(ids).contains(empHo.getId()).doesNotContain(empNorth.getId(), empSub.getId(), empSouth.getId());
    }

    @Test void explicitRoIdOutsideScope_yieldsAnEmptyPage_notA403() throws Exception {
        Set<Long> ids = listIds(officeNorth, roSouth.getId());
        assertThat(ids).isEmpty();
    }

    @Test void noPermission_isForbidden() throws Exception {
        mvc.perform(get("/api/employees").with(as(noPermission))).andExpect(status().isForbidden());
    }

    @Test void unauthenticated_isUnauthorized() throws Exception {
        mvc.perform(get("/api/employees")).andExpect(status().isUnauthorized());
    }

    // ---- Direct lookup (BOLA): GET /api/employees/{id} -------------------------------------------------------

    @Test void office_directLookup_crossOfficeIsForbidden_sameOfficeIsOk() throws Exception {
        mvc.perform(get("/api/employees/" + empNorth.getId()).with(as(officeNorth))).andExpect(status().isOk());
        mvc.perform(get("/api/employees/" + empSouth.getId()).with(as(officeNorth))).andExpect(status().isForbidden());
    }

    @Test void self_alwaysReachableRegardlessOfScope() throws Exception {
        mvc.perform(get("/api/employees/" + noPermission.getId()).with(as(noPermission))).andExpect(status().isOk());
    }

    // ---- PAN unmask: requires EMPLOYEE_PII_UNMASK_VIEW in addition to office authorisation --------------------

    @Test void officeScopedDirectoryAccess_withoutThePiiPermission_stillMasksPan() throws Exception {
        // officeNorth (HR_MAKER_BILL) can read empNorth's record (same office) but holds no
        // EMPLOYEE_PII_UNMASK_VIEW grant - office authorisation alone must not unmask PAN.
        String pan = mvc.perform(get("/api/employees/" + empNorth.getId()).with(as(officeNorth)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String masked = json.readTree(pan).get("panNumber").asText();
        assertThat(masked).isNotEqualTo(empNorth.getPanNumber()).endsWith(empNorth.getPanNumber().substring(empNorth.getPanNumber().length() - 4));
    }

    @Test void allJciPiiGrant_seesUnmaskedPan() throws Exception {
        String body = mvc.perform(get("/api/employees/" + empNorth.getId()).with(as(piiAllJci)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("panNumber").asText()).isEqualTo(empNorth.getPanNumber());
    }

    @Test void self_alwaysSeesOwnUnmaskedPan() throws Exception {
        String body = mvc.perform(get("/api/employees/" + empNorth.getId()).with(jwt().jwt(j -> j.subject("eds-self").claim("employee_id", empNorth.getId()))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("panNumber").asText()).isEqualTo(empNorth.getPanNumber());
    }
}
