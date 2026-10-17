package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeFunctionalRoleAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Routing of a monthly late-attendance case to its competent authority: database-driven, narrow HoD self-exception, fail-closed on missing or ambiguous data. */
class LateCondonationAuthorityResolverTest {
    private static final LocalDate ON = LocalDate.of(2026, 9, 26);
    private EmployeeFunctionalRoleAssignmentRepository roles;
    private LateCondonationAuthorityResolver resolver;
    private Designation designation;
    private RegionalOffice ho, kolkata, guwahati;
    private Department finance, vigilance, operations, marketing;

    private PostAuthorityResolver postAuthorityResolver;

    @BeforeEach void setUp() {
        roles = mock(EmployeeFunctionalRoleAssignmentRepository.class);
        postAuthorityResolver = mock(PostAuthorityResolver.class);
        resolver = new LateCondonationAuthorityResolver(roles, postAuthorityResolver);
        designation = new Designation("Officer");
        ho = office(1L, "Head Office", OfficeType.HEAD_OFFICE); kolkata = office(2L, "Kolkata RO", OfficeType.REGIONAL_OFFICE); guwahati = office(3L, "Guwahati RO", OfficeType.REGIONAL_OFFICE);
        finance = dept(10L, "FIN", "Finance"); vigilance = dept(11L, "VIG", "Vigilance"); operations = dept(12L, "OPS", "Operations"); marketing = dept(13L, "MKT", "Marketing");
        when(roles.findActiveByEmployeeId(anyLong(), any())).thenReturn(List.of());
        when(roles.findActiveByRoleCode(any(), any())).thenReturn(List.of());
        when(roles.findActiveByRoleCodeAndDepartment(any(), anyLong(), any())).thenReturn(List.of());
        when(roles.findActiveByRoleCodeAndOffice(any(), anyLong(), any())).thenReturn(List.of());
        // Default: no POST-08 authority configured anywhere, until a test stubs a specific scope RESOLVED/AMBIGUOUS.
        when(postAuthorityResolver.resolve(any(), any(), any())).thenAnswer(inv -> vacant(inv.getArgument(0), inv.getArgument(1)));
    }

    private PostAuthorityResolver.Resolution vacant(PostAuthorityType type, PostAuthorityResolver.ScopeKey scope) {
        return new PostAuthorityResolver.Resolution(type, scope, ON, PostAuthorityResolver.ResolutionStatus.VACANT, null, null, null, null, "NO_AUTHORITY_CONFIGURED", "No effective configuration.");
    }
    private void stubResolved(PostAuthorityType type, PostAuthorityResolver.ScopeKey scope, Employee holder) {
        doReturn(new PostAuthorityResolver.Resolution(type, scope, ON, PostAuthorityResolver.ResolutionStatus.RESOLVED, null, null, holder, AssignmentType.SUBSTANTIVE, null, null))
                .when(postAuthorityResolver).resolve(type, scope, ON);
    }
    private void stubAmbiguous(PostAuthorityType type, PostAuthorityResolver.ScopeKey scope) {
        doReturn(new PostAuthorityResolver.Resolution(type, scope, ON, PostAuthorityResolver.ResolutionStatus.AMBIGUOUS, null, null, null, null, "AMBIGUOUS", "More than one effective holder."))
                .when(postAuthorityResolver).resolve(type, scope, ON);
    }

    private RegionalOffice office(Long id, String name, OfficeType type) {
        RegionalOffice o = new RegionalOffice("0" + id, name, "West Bengal", CityClass.X, true); ReflectionTestUtils.setField(o, "id", id); ReflectionTestUtils.setField(o, "officeType", type); return o;
    }
    private Department dept(Long id, String code, String name) { Department d = new Department(code, name); ReflectionTestUtils.setField(d, "id", id); return d; }
    private Employee emp(long id, Department d, RegionalOffice o) {
        Employee e = new Employee("E" + id, "First" + id, "Last", "e" + id + "@example.com", LocalDate.of(2010, 1, 1), d, designation);
        ReflectionTestUtils.setField(e, "id", id); e.setRegionalOffice(o); return e;
    }
    private EmployeeFunctionalRoleAssignment assignment(String roleCode, Employee holder, Department d) {
        FunctionalRoleMaster role = mock(FunctionalRoleMaster.class); when(role.getRoleCode()).thenReturn(roleCode); when(role.isActive()).thenReturn(true);
        EmployeeFunctionalRoleAssignment a = mock(EmployeeFunctionalRoleAssignment.class);
        when(a.getRole()).thenReturn(role); when(a.getEmployee()).thenReturn(holder); when(a.getDepartment()).thenReturn(d);
        return a;
    }

    @Test void headOfficeEmployeeRoutesToTheHoDOfTheirDepartment() {
        Employee hod = emp(100, finance, ho), staff = emp(1, finance, ho);
        stubResolved(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(10L), hod);
        var r = resolver.resolve(staff, ON);
        assertThat(r.type()).isEqualTo(LateCondonationBatch.Type.HOD); assertThat(r.authority().getId()).isEqualTo(100L); assertThat(r.scope()).isEqualTo("Finance");
    }

    @Test void vigilanceEmployeeRoutesToTheCvoThroughTheFunctionalCharge_notAFakePost() {
        Employee cvo = emp(200, operations, ho), staff = emp(2, vigilance, ho);
        doReturn(List.of(assignment("CHIEF_VIGILANCE_OFFICER", cvo, null))).when(roles).findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER", ON);
        var r = resolver.resolve(staff, ON);
        assertThat(r.type()).isEqualTo(LateCondonationBatch.Type.CVO); assertThat(r.roleCode()).isEqualTo("CHIEF_VIGILANCE_OFFICER"); assertThat(r.authority().getId()).isEqualTo(200L);
    }

    /** JCI rule: the CVO is a HoD for condonation governance - the designated HoD's self-approval exception applies (batch type HOD: the only type a self-decision is allowed for). */
    @Test void theCvosOwnCaseRoutesToTheCvoHimself_asADesignatedHoD_throughTheFunctionalCharge() {
        Employee cvo = emp(200, vigilance, ho);
        doReturn(List.of(assignment("CHIEF_VIGILANCE_OFFICER", cvo, null))).when(roles).findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER", ON);
        var r = resolver.resolve(cvo, ON);
        assertThat(r.authority().getId()).isEqualTo(200L); assertThat(r.roleCode()).isEqualTo("CHIEF_VIGILANCE_OFFICER"); assertThat(r.type()).isEqualTo(LateCondonationBatch.Type.HOD);
    }

    @Test void theCvosOwnCaseIsRecognisedFromTheFunctionalChargeEvenWhenTheCvoSitsInAnotherDepartment() {
        Employee cvo = emp(200, operations, ho);
        var charge = assignment("CHIEF_VIGILANCE_OFFICER", cvo, null);
        doReturn(List.of(charge)).when(roles).findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER", ON);
        doReturn(List.of(charge)).when(roles).findActiveByEmployeeId(200L, ON);
        var r = resolver.resolve(cvo, ON);
        assertThat(r.authority().getId()).isEqualTo(200L); assertThat(r.roleCode()).isEqualTo("CHIEF_VIGILANCE_OFFICER");
    }

    @Test void vigilanceRoutingFailsClosedWhenNoCvoIsAssigned_orTwoAreAssigned() {
        Employee staff = emp(2, vigilance, ho);
        assertThatThrownBy(() -> resolver.resolve(staff, ON)).hasMessageContaining("AUTHORITY_NOT_CONFIGURED");
        doReturn(List.of(assignment("CHIEF_VIGILANCE_OFFICER", emp(200, vigilance, ho), null), assignment("CHIEF_VIGILANCE_OFFICER", emp(201, vigilance, ho), null))).when(roles).findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER", ON);
        assertThatThrownBy(() -> resolver.resolve(staff, ON)).hasMessageContaining("AUTHORITY_AMBIGUOUS");
    }

    @Test void aRegionalManagerCanNeverApproveTheirOwnCase_evenWhenTheyAreTheOnlyOperationsMarketingAuthorityResolved() {
        Employee rm = emp(300, finance, kolkata);
        stubResolved(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(2L), rm);
        doReturn(List.of(assignment("GM_OPERATIONS_MARKETING", rm, null))).when(roles).findActiveByRoleCode("GM_OPERATIONS_MARKETING", ON);
        assertThatThrownBy(() -> resolver.resolve(rm, ON)).isInstanceOf(LateCondonationAuthorityResolver.RoutingException.class).hasMessageContaining("RM_SELF_CASE_NOT_ALLOWED");
    }

    @Test void fieldRegionAndDpcEmployeesRouteToTheRegionalManagerOfTheirControllingOffice() {
        Employee rmKol = emp(300, finance, kolkata), rmGuw = emp(301, finance, guwahati), staff = emp(3, finance, guwahati);
        stubResolved(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(2L), rmKol);
        stubResolved(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(3L), rmGuw);
        assertThat(resolver.resolve(staff, ON).authority().getId()).isEqualTo(301L);
        DepartmentalPurchaseCentre dpc = new DepartmentalPurchaseCentre(kolkata, "D1", "DPC One", "Nadia", "West Bengal", true);
        Employee atDpc = emp(4, finance, null); atDpc.setDepartmentalPurchaseCentre(dpc);
        var viaDpc = resolver.resolve(atDpc, ON);
        assertThat(viaDpc.type()).isEqualTo(LateCondonationBatch.Type.REGIONAL_MANAGER); assertThat(viaDpc.authority().getId()).isEqualTo(300L);
    }

    @Test void aRegionalManagersOwnCaseGoesToTheHoDOperationsMarketing_neverToThemselves() {
        Employee rm = emp(300, finance, kolkata), gm = emp(400, operations, ho);
        stubResolved(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(2L), rm);
        doReturn(List.of(assignment("GM_OPERATIONS_MARKETING", gm, null))).when(roles).findActiveByRoleCode("GM_OPERATIONS_MARKETING", ON);
        var r = resolver.resolve(rm, ON);
        assertThat(r.type()).isEqualTo(LateCondonationBatch.Type.HOD_OPERATIONS_MARKETING); assertThat(r.authority().getId()).isEqualTo(400L); assertThat(r.authority().getId()).isNotEqualTo(rm.getId());
    }

    @Test void aRegionalManagersOwnCaseFallsBackToASingleOperationsOrMarketingHoD_andFailsClosedWhenAmbiguousOrMissing() {
        Employee rm = emp(300, finance, kolkata), opsHod = emp(401, operations, ho), mktHod = emp(402, marketing, ho);
        stubResolved(PostAuthorityType.REGIONAL_MANAGER, PostAuthorityResolver.ScopeKey.regionalOffice(2L), rm);
        assertThatThrownBy(() -> resolver.resolve(rm, ON)).hasMessageContaining("AUTHORITY_NOT_CONFIGURED");
        doReturn(List.of(assignment("HOD", opsHod, operations), assignment("HOD", emp(100, finance, ho), finance))).when(roles).findActiveByRoleCode("HOD", ON);
        assertThat(resolver.resolve(rm, ON).authority().getId()).isEqualTo(401L);
        doReturn(List.of(assignment("HOD", opsHod, operations), assignment("HOD", mktHod, marketing))).when(roles).findActiveByRoleCode("HOD", ON);
        assertThatThrownBy(() -> resolver.resolve(rm, ON)).isInstanceOf(LateCondonationAuthorityResolver.RoutingException.class).hasMessageContaining("AUTHORITY_AMBIGUOUS");
    }

    @Test void aDesignatedHoDsOwnCaseRoutesToThemselves_asTheExplicitBusinessException_butNotByRoleName() {
        Employee hod = emp(100, finance, ho);
        stubResolved(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(10L), hod);
        var r = resolver.resolve(hod, ON);
        assertThat(r.type()).isEqualTo(LateCondonationBatch.Type.HOD); assertThat(r.authority().getId()).isEqualTo(hod.getId());
        // the same person is NOT the HoD of another department (no configuration there - the default stub): there the routing does not resolve to them
        Employee other = emp(5, marketing, ho);
        assertThatThrownBy(() -> resolver.resolve(other, ON)).hasMessageContaining("AUTHORITY_NOT_CONFIGURED");
    }

    @Test void missingPostingOrDuplicateHoDFailsClosed() {
        Employee noPost = emp(6, finance, null);
        assertThatThrownBy(() -> resolver.resolve(noPost, ON)).hasMessageContaining("POSTING_NOT_RESOLVED");
        Employee staff = emp(7, finance, ho);
        stubAmbiguous(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(10L));
        assertThatThrownBy(() -> resolver.resolve(staff, ON)).hasMessageContaining("AUTHORITY_AMBIGUOUS");
    }
}
