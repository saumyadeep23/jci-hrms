package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gate C authorization of the Service Book timeline (both read paths: GET /api/service-book/{id}/timeline and GET /api/v1/employees/{id}/service-book) over HTTP with the REAL SecurityConfig and
 * DB-backed RBAC + scope (ALL_JCI / OFFICE / REGION / HO, resolved live from the grantee's own
 * current posting - V270; SELF covers only oneself). No JWT role name grants anything: SYSTEM_ADMIN,
 * SUPER_ADMIN and even a legacy HR_ADMIN token claim without a DB grant are denied. All employees / offices are synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ServiceBookGateCSecurityIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired RegionalOfficeRepository offices; @Autowired EmployeeServiceBookRepository serviceBook;
    private final List<Long> grants = new ArrayList<>();
    private Employee plainUser, sysAdmin, hrBillMaker, hrLegacy, hrAll, makerAll, hrOffice1, hrHo, hrRegion, hrSelf;
    private Employee subject1, subject2, subjectHo;

    private static final AtomicInteger OFFICE = new AtomicInteger(30);
    private static String officeCode() { return String.format("%02d", 30 + OFFICE.getAndIncrement() % 30); }

    @BeforeEach void setUp() {
        RegionalOffice ro1 = offices.save(new RegionalOffice(officeCode(), "SB RO A " + seq, "State", CityClass.X, true));
        RegionalOffice ro2 = offices.save(new RegionalOffice(officeCode(), "SB RO B " + seq, "State", CityClass.X, true));
        RegionalOffice ho = new RegionalOffice(officeCode(), "SB HO " + seq, "State", CityClass.X, true); ho.setOfficeType(OfficeType.HEAD_OFFICE); ho = offices.save(ho);

        plainUser = regular("SBU", Gender.MALE); sysAdmin = regular("SBS", Gender.FEMALE); hrBillMaker = regular("SBB", Gender.MALE); hrLegacy = regular("SBL", Gender.FEMALE);
        hrAll = regular("SBA", Gender.MALE); makerAll = regular("SBM", Gender.FEMALE);
        // Office-access scope enforcement (V270): OFFICE/REGION/HO are resolved from the grantee's
        // OWN current posting, not a scope_value - so hrOffice1/hrHo/hrRegion must actually be posted
        // at the office their scope is meant to reach.
        hrOffice1 = at(regular("SBO", Gender.MALE), ro1); hrHo = at(regular("SBH", Gender.FEMALE), ho); hrRegion = at(regular("SBR", Gender.MALE), ro1);
        hrSelf = regular("SBF", Gender.FEMALE);
        grant(plainUser, "USER", ScopeType.ALL_JCI, null); grant(sysAdmin, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null); grant(hrBillMaker, "HR_MAKER_BILL", ScopeType.ALL_JCI, null);
        grant(hrLegacy, "HR_ADMIN", ScopeType.ALL_JCI, null); grant(hrAll, "HR_ADMIN_PERS", ScopeType.ALL_JCI, null); grant(makerAll, "HR_MAKER_PERS", ScopeType.ALL_JCI, null);
        grant(hrOffice1, "HR_ADMIN_PERS", ScopeType.OFFICE, null); grant(hrHo, "HR_ADMIN_PERS", ScopeType.HO, null);
        grant(hrRegion, "HR_ADMIN_PERS", ScopeType.REGION, null); grant(hrSelf, "HR_ADMIN_PERS", ScopeType.SELF, null);

        subject1 = at(regular("SBX", Gender.MALE), ro1); subject2 = at(regular("SBY", Gender.FEMALE), ro2); subjectHo = at(regular("SBZ", Gender.MALE), ho);
        for (Employee e : List.of(subject1, subject2, subjectHo, hrSelf)) {
            EmployeeServiceBook entry = new EmployeeServiceBook(e, LocalDate.of(2041, 3, 4), "EOL_LWP"); entry.setMigrated(false);
            entry.setRemarks("Extraordinary Leave sanctioned from 04-03-2041 to 02-04-2041 (30 days). Leave application LV-1.");
            entry.linkLeaveSource("LEAVE_APPLICATION", 900_000L + e.getId(), null, null, null);
            serviceBook.saveAndFlush(entry);
        }
    }

    @AfterEach void cleanUp() {
        tx.executeWithoutResult(s -> grants.forEach(id -> roleAssignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "service book security IT cleanup"); roleAssignments.save(a); } })));
    }

    private void grant(Employee e, String role, ScopeType scope, Long scopeValue) {
        ApplicationUser u = users.findByEmployee_Id(e.getId()).orElseGet(() -> users.save(new ApplicationUser(e, "sb-" + seq + "-" + e.getId())));
        grants.add(roleAssignments.save(new UserRoleAssignment(u, role, scope, scopeValue, null)).getId());
    }

    private Employee at(Employee e, RegionalOffice office) { e.setRegionalOffice(office); return employees.save(e); }

    private RequestPostProcessor as(Employee e, String... jwtRoles) {
        List<org.springframework.security.core.GrantedAuthority> authorities = new ArrayList<>(); authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
        for (String r : jwtRoles) authorities.add(new SimpleGrantedAuthority("ROLE_" + r));
        return jwt().jwt(j -> j.subject("sb-" + e.getId()).claim("employee_id", e.getId())).authorities(authorities);
    }

    private static List<String> paths(Employee target) {
        return List.of("/api/service-book/" + target.getId() + "/timeline", "/api/v1/employees/" + target.getId() + "/service-book");
    }

    private void expect(Employee caller, Employee target, int httpStatus, String... jwtRoles) throws Exception {
        for (String path : paths(target)) {
            int actual = mvc.perform(get(path).with(as(caller, jwtRoles))).andReturn().getResponse().getStatus();
            assertThat(actual).as("%s reading %s", caller.getEmployeeCode(), path).isEqualTo(httpStatus);
        }
    }

    // ---- C34 / C35 / C37: permission, not role name ---------------------------------------------------------------------------------------------------------

    @Test void c34_c35_c37_onlyTheDbBackedPermissionOpensAnotherEmployeesServiceBook_noRoleNameDoes() throws Exception {
        for (String path : paths(subject1)) mvc.perform(get(path)).andExpect(status().isUnauthorized());
        // unauthorised: an ordinary user, SYSTEM_ADMIN (holds EMPLOYEE_VIEW at ALL_JCI - not reused), an HR role without the permission (HR_MAKER_BILL)
        for (Employee denied : List.of(plainUser, sysAdmin, hrBillMaker)) expect(denied, subject1, 403);
        // role NAMES in the token never grant anything without the DB grant: SYSTEM_ADMIN, SUPER_ADMIN and the legacy HR_ADMIN claim
        expect(sysAdmin, subject1, 403, "SYSTEM_ADMIN", "SUPER_ADMIN", "HR_ADMIN");
        expect(plainUser, subject1, 403, "HR_ADMIN", "SUPER_ADMIN");
        // authorised: HR_ADMIN (legacy access preserved through its DB grant), HR_ADMIN_PERS, HR_MAKER_PERS at ALL_JCI - with no role name in the token at all
        for (Employee hr : List.of(hrLegacy, hrAll, makerAll)) for (Employee target : List.of(subject1, subject2, subjectHo)) expect(hr, target, 200);
        // the response is the Service Book with its Leave source trace
        JsonNode rows = json.readTree(mvc.perform(get(paths(subject1).get(0)).with(as(hrAll))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("eventType").asText()).isEqualTo("EOL_LWP");
        assertThat(rows.get(0).get("leaveSourceType").asText()).isEqualTo("LEAVE_APPLICATION");
        assertThat(rows.get(0).get("remarks").asText()).startsWith("Extraordinary Leave sanctioned from");
    }

    // ---- C36 / C38: BOLA and scope; REGION fails closed ---------------------------------------------------------------------------------------------------

    @Test void c36_c38_scopeAndOwnership_officeHoSelf_regionFailsClosed_wrongEmployeeDenied_noExistenceLeak() throws Exception {
        // the caller's own Service Book, with no role at all
        expect(subject1, subject1, 200); expect(subject2, subject2, 200);
        // wrong employee (BOLA): an employee cannot read a colleague's, whatever their office
        expect(subject1, subject2, 403); expect(subject2, subject1, 403); expect(subject1, subjectHo, 403);
        // OFFICE scope: only that office's employees
        expect(hrOffice1, subject1, 200); expect(hrOffice1, subject2, 403); expect(hrOffice1, subjectHo, 403);
        // HO scope: only head-office employees
        expect(hrHo, subjectHo, 200); expect(hrHo, subject1, 403); expect(hrHo, subject2, 403);
        // SELF scope covers only the caller's own record
        expect(hrSelf, hrSelf, 200); for (Employee target : List.of(subject1, subject2, subjectHo)) expect(hrSelf, target, 403);
        // REGION (V270): hrRegion is posted at ro1 itself, so its region group is just {ro1} here (no
        // subordinate offices in this fixture) - same reach as OFFICE for this particular setup.
        expect(hrRegion, subject1, 200); expect(hrRegion, subject2, 403); expect(hrRegion, subjectHo, 403);
        // a non-existent employee: an unauthorised caller learns nothing (403, not 404); an authorised one gets 404
        expect(plainUser, missing(), 403); expect(hrAll, missing(), 404);
    }

    /** An id that belongs to no employee (only the id is used to build the request path). */
    private Employee missing() {
        Employee ghost = new Employee("EMP-NONE-" + seq, "x", "y", "none" + seq + "@example.com", LocalDate.of(2010, 1, 1), dept, designation);
        org.springframework.test.util.ReflectionTestUtils.setField(ghost, "id", 999_999_000L + seq);
        return ghost;
    }
}
