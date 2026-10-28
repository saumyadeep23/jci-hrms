package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.OfficeType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Office-access scope enforcement (V270 / VAPT VRA-H1): OFFICE/REGION/HO now resolve LIVE from
 * both the caller's and the target's own current posting via a real {@link OfficeHierarchyResolver}
 * (wired to the same mocked {@link RegionalOfficeRepository} these tests already stub), not from a
 * value frozen on the {@link UserRoleAssignment} at grant time. Fixture: one HEAD_OFFICE, two
 * regions (RO-North id 10 with subordinate offices 11/12; RO-South id 20 with subordinate offices
 * 21/22), and one WAREHOUSE (id 30, no parent - OFFICE still resolves for it, REGION/HO fail closed).
 */
@ExtendWith(MockitoExtension.class)
class RbacSecurityTest {

    private static final String PERMISSION = "CPF_SANCTION";
    private static final Long CALLER_ID = 1L;
    private static final Long TARGET_ID = 2L;

    private static final Long HO_ID = 100L;
    private static final Long RO_NORTH_ID = 10L;
    private static final Long SUB_NORTH_1_ID = 11L;
    private static final Long SUB_NORTH_2_ID = 12L;
    private static final Long RO_SOUTH_ID = 20L;
    private static final Long SUB_SOUTH_1_ID = 21L;
    private static final Long SUB_SOUTH_2_ID = 22L;
    private static final Long WAREHOUSE_ID = 30L;

    @Mock
    private UserRoleAssignmentRepository assignmentRepository;
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private RegionalOfficeRepository regionalOfficeRepository;

    private RbacSecurity rbac;
    private ApplicationUser callerUser;

    private RegionalOffice ho;
    private RegionalOffice roNorth;
    private RegionalOffice subNorth1;
    private RegionalOffice subNorth2;
    private RegionalOffice roSouth;
    private RegionalOffice subSouth1;
    private RegionalOffice warehouse;

    @BeforeEach
    void setUp() {
        rbac = new RbacSecurity(assignmentRepository, employeeRepository, mockUserRepository(), regionalOfficeRepository,
                new OfficeHierarchyResolver(regionalOfficeRepository));
        Employee callerEmployee = employeeWithOffice(CALLER_ID, null);
        callerUser = new ApplicationUser(callerEmployee, "caller@jcimail.in");
        ReflectionTestUtils.setField(callerUser, "id", 100L);

        ho = officeWithId(HO_ID, OfficeType.HEAD_OFFICE, null);
        roNorth = officeWithId(RO_NORTH_ID, OfficeType.REGIONAL_OFFICE, null);
        subNorth1 = officeWithId(SUB_NORTH_1_ID, OfficeType.SUBORDINATE_OFFICE, RO_NORTH_ID);
        subNorth2 = officeWithId(SUB_NORTH_2_ID, OfficeType.SUBORDINATE_OFFICE, RO_NORTH_ID);
        roSouth = officeWithId(RO_SOUTH_ID, OfficeType.REGIONAL_OFFICE, null);
        subSouth1 = officeWithId(SUB_SOUTH_1_ID, OfficeType.SUBORDINATE_OFFICE, RO_SOUTH_ID);
        warehouse = officeWithId(WAREHOUSE_ID, OfficeType.WAREHOUSE, null);

        lenient().when(regionalOfficeRepository.findById(RO_NORTH_ID)).thenReturn(Optional.of(roNorth));
        lenient().when(regionalOfficeRepository.findById(RO_SOUTH_ID)).thenReturn(Optional.of(roSouth));
        lenient().when(regionalOfficeRepository.findByParentRoId(RO_NORTH_ID)).thenReturn(List.of(subNorth1, subNorth2));
        lenient().when(regionalOfficeRepository.findByParentRoId(RO_SOUTH_ID)).thenReturn(List.of(subSouth1));
    }

    private ApplicationUserRepository mockUserRepository() {
        ApplicationUserRepository repo = org.mockito.Mockito.mock(ApplicationUserRepository.class);
        return repo;
    }

    private JwtAuthenticationToken tokenFor(Long employeeId) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("test")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600))
                .claim("employee_id", String.valueOf(employeeId)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE")));
    }

    private UserRoleAssignment assignmentWithScope(ScopeType scopeType) {
        return new UserRoleAssignment(callerUser, "FIN_ADMIN_CPF", scopeType, null, null);
    }

    private Employee employeeWithOffice(Long id, RegionalOffice office) {
        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-" + id, "First", "Last", "e" + id + "@example.com",
                java.time.LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", id);
        if (office != null) {
            employee.setRegionalOffice(office);
        }
        return employee;
    }

    private Employee employeeWithDpcOnly(Long id, RegionalOffice officeViaDpc) {
        Employee employee = employeeWithOffice(id, null);
        DepartmentalPurchaseCentre dpc = new DepartmentalPurchaseCentre(officeViaDpc, "DPC-" + id, "DPC " + id, "District", "100000", true);
        employee.setDepartmentalPurchaseCentre(dpc);
        return employee;
    }

    private RegionalOffice officeWithId(Long id, OfficeType type, Long parentRoId) {
        RegionalOffice office = new RegionalOffice("RO-" + id, "Office " + id, "DL", in.gov.jci.hrms.entity.CityClass.X, true);
        ReflectionTestUtils.setField(office, "id", id);
        ReflectionTestUtils.setField(office, "officeType", type);
        if (parentRoId != null) {
            office.setParentRoId(parentRoId);
        }
        return office;
    }

    private void callerAt(RegionalOffice office) {
        when(employeeRepository.findById(CALLER_ID)).thenReturn(Optional.of(employeeWithOffice(CALLER_ID, office)));
    }

    private void targetAt(RegionalOffice office) {
        when(employeeRepository.findById(TARGET_ID)).thenReturn(Optional.of(employeeWithOffice(TARGET_ID, office)));
    }

    @Test void postAuthorityOfficeCoverageUsesTheSameOfficeRule() {
        callerAt(roNorth); targetAt(roSouth);
        when(assignmentRepository.findActiveAssignmentsByEmployee(CALLER_ID))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        assertThat(rbac.hasOfficeScope(tokenFor(CALLER_ID), TARGET_ID)).isFalse();
        targetAt(roNorth);
        assertThat(rbac.hasOfficeScope(tokenFor(CALLER_ID), TARGET_ID)).isTrue();
    }

    @Test void postAuthorityGlobalDashboardScopeRequiresAllJciRatherThanHo() {
        when(assignmentRepository.findActiveAssignmentsByEmployee(CALLER_ID))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        assertThat(rbac.hasAllJciScope(tokenFor(CALLER_ID))).isFalse();
        when(assignmentRepository.findActiveAssignmentsByEmployee(CALLER_ID))
                .thenReturn(List.of(assignmentWithScope(ScopeType.ALL_JCI)));
        assertThat(rbac.hasAllJciScope(tokenFor(CALLER_ID))).isTrue();
    }

    @Test
    void hasPermission_noJwtEmployeeId_returnsFalse() {
        var anon = new org.springframework.security.authentication.AnonymousAuthenticationToken(
                "key", "anon", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        assertThat(rbac.hasPermission(anon, PERMISSION)).isFalse();
    }

    @Test
    void hasPermission_noGrantingAssignment_returnsFalse() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION)).thenReturn(List.of());
        assertThat(rbac.hasPermission(tokenFor(CALLER_ID), PERMISSION)).isFalse();
    }

    @Test
    void hasPermission_withAnyGrantingAssignment_returnsTrue() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.SELF)));
        assertThat(rbac.hasPermission(tokenFor(CALLER_ID), PERMISSION)).isTrue();
    }

    // ---- hasPermissionInScope: ALL_JCI / SELF (unchanged) -------------------------------------------------

    @Test
    void hasPermissionInScope_allJci_alwaysCovers() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.ALL_JCI)));
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, 999L)).isTrue();
    }

    @Test
    void hasPermissionInScope_self_onlyCoversOwnEmployeeId() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.SELF)));

        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, CALLER_ID)).isTrue();
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    // ---- hasPermissionInScope: OFFICE - now resolved from the CALLER's own live posting -------------------

    @Test
    void hasPermissionInScope_office_coversOnlyAnExactMatchOnTheCallersOwnOffice() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(subNorth1);
        targetAt(subNorth1);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();

        targetAt(subNorth2);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_office_worksForAWarehousePosting() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(warehouse);
        targetAt(warehouse);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
    }

    @Test
    void hasPermissionInScope_office_deniesWhenCallerPostingIsUnresolvable() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(null);
        targetAt(subNorth1);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_office_resolvesACallerPostedOnlyAtADpc() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        when(employeeRepository.findById(CALLER_ID)).thenReturn(Optional.of(employeeWithDpcOnly(CALLER_ID, subNorth1)));
        targetAt(subNorth1);

        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
    }

    // ---- hasPermissionInScope: REGION - now real, resolved from the caller's own region -------------------

    @Test
    void hasPermissionInScope_region_fromAnRoPosting_coversTheRoAndItsSiblings() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(roNorth);

        targetAt(roNorth);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
        targetAt(subNorth1);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
        targetAt(subNorth2);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
    }

    @Test
    void hasPermissionInScope_region_fromASubordinateOfficePosting_alsoCoversTheRoAndSiblings() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(subNorth1);

        targetAt(roNorth);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
        targetAt(subNorth2);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
    }

    @Test
    void hasPermissionInScope_region_deniesHoAndTheOtherRegion() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(roNorth);

        targetAt(ho);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
        targetAt(roSouth);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
        targetAt(subSouth1);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_region_deniesEverythingWhenCallerIsHoPosted_failsClosed() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(ho);
        targetAt(ho);

        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_region_deniesEverythingWhenCallerIsWarehousePosted_failsClosed() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(warehouse);
        targetAt(warehouse);

        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    // ---- hasPermissionInScope: HO - now also checks the CALLER's own posting (the VRA-H1 gap) --------------

    @Test
    void hasPermissionInScope_ho_coversOnlyHeadOfficeToHeadOffice() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        callerAt(ho);

        targetAt(ho);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isTrue();
        targetAt(roNorth);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_ho_deniesWhenCallerIsNotHoPosted_failsClosed() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        callerAt(roNorth);
        targetAt(ho);

        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID)).isFalse();
    }

    @Test
    void hasPermissionInScope_ho_livenessAcrossATransfer_sameAssignmentRowDifferentOutcome() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        targetAt(ho);

        callerAt(roNorth);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID))
                .as("not yet HO-posted").isFalse();

        callerAt(ho);
        assertThat(rbac.hasPermissionInScope(tokenFor(CALLER_ID), PERMISSION, TARGET_ID))
                .as("same grant, now HO-posted - no UserRoleAssignment edit needed").isTrue();
    }

    // ---- resolveScopedAccess (TDS Workspace / Employee Directory list scoping) -----------------------------

    @Test
    void resolveScopedAccess_noJwtEmployeeId_returnsNone() {
        var anon = new org.springframework.security.authentication.AnonymousAuthenticationToken(
                "key", "anon", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        assertThat(rbac.resolveScopedAccess(anon, PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    @Test
    void resolveScopedAccess_allJciGrant_returnsAllJci_evenAmongOtherGrants() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE), assignmentWithScope(ScopeType.ALL_JCI)));
        callerAt(subNorth1);

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.AllJci.class);
    }

    @Test
    void resolveScopedAccess_officeGrant_returnsTheCallersOwnOfficeId_notAFrozenScopeValue() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(subNorth1);

        var access = rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION);
        assertThat(access).isInstanceOf(ScopedAccess.Offices.class);
        assertThat(((ScopedAccess.Offices) access).officeIds()).containsExactly(SUB_NORTH_1_ID);
    }

    @Test
    void resolveScopedAccess_officeGrant_contributesNothingWhenCallerPostingUnresolvable() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(null);

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    @Test
    void resolveScopedAccess_regionGrant_resolvesTheWholeRegionGroup() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(roNorth);

        var access = rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION);
        assertThat(access).isInstanceOf(ScopedAccess.Offices.class);
        assertThat(((ScopedAccess.Offices) access).officeIds()).containsExactlyInAnyOrder(RO_NORTH_ID, SUB_NORTH_1_ID, SUB_NORTH_2_ID);
    }

    @Test
    void resolveScopedAccess_regionGrant_contributesNothingWhenCallerIsHoPosted_failsClosed() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.REGION)));
        callerAt(ho);

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    @Test
    void resolveScopedAccess_hoGrant_resolvesToActualHeadOfficeIds_onlyWhenCallerIsHoPosted() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        callerAt(ho);
        when(regionalOfficeRepository.findByOfficeType(OfficeType.HEAD_OFFICE)).thenReturn(List.of(ho));

        var access = rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION);
        assertThat(access).isInstanceOf(ScopedAccess.Offices.class);
        assertThat(((ScopedAccess.Offices) access).officeIds()).containsExactly(HO_ID);
    }

    @Test
    void resolveScopedAccess_hoGrant_contributesNothingWhenCallerIsNotHoPosted_failsClosed() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.HO)));
        callerAt(roNorth);

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    @Test
    void resolveScopedAccess_selfGrant_contributesNothing_returnsNone() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION))
                .thenReturn(List.of(assignmentWithScope(ScopeType.SELF)));

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    @Test
    void resolveScopedAccess_noGrants_returnsNone() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, PERMISSION)).thenReturn(List.of());

        assertThat(rbac.resolveScopedAccess(tokenFor(CALLER_ID), PERMISSION)).isInstanceOf(ScopedAccess.None.class);
    }

    // ---- hasHrDirectoryRoleInScope / mayEditAnotherEmployeeRecord / mayViewUnmaskedEmployeePii --------------
    // (office-scope-aware replacements for the old flat role-membership checks; thin delegation to
    // hasPermissionInScope with the three new V270 permission codes, verified end to end once here)

    @Test
    void hasHrDirectoryRoleInScope_delegatesToEmployeeDirectoryViewPermissionInScope() {
        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, RbacPermission.EMPLOYEE_DIRECTORY_VIEW))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        callerAt(subNorth1);
        targetAt(subNorth1);

        assertThat(rbac.hasHrDirectoryRoleInScope(tokenFor(CALLER_ID), TARGET_ID)).isTrue();

        targetAt(subNorth2);
        assertThat(rbac.hasHrDirectoryRoleInScope(tokenFor(CALLER_ID), TARGET_ID)).isFalse();
    }

    @Test
    void mayEditAnotherEmployeeRecord_deniesSelfEditViaThisPath_andDelegatesOtherwise() {
        assertThat(rbac.mayEditAnotherEmployeeRecord(tokenFor(CALLER_ID), CALLER_ID)).isFalse();

        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, RbacPermission.EMPLOYEE_RECORD_EDIT))
                .thenReturn(List.of(assignmentWithScope(ScopeType.ALL_JCI)));
        assertThat(rbac.mayEditAnotherEmployeeRecord(tokenFor(CALLER_ID), TARGET_ID)).isTrue();
    }

    @Test
    void mayViewUnmaskedEmployeePii_trueForSelf_regardlessOfPermission() {
        assertThat(rbac.mayViewUnmaskedEmployeePii(tokenFor(CALLER_ID), CALLER_ID)).isTrue();
    }

    @Test
    void mayViewUnmaskedEmployeePii_requiresTheDedicatedPermission_inScope() {
        callerAt(subNorth1);
        targetAt(subNorth1);

        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, RbacPermission.EMPLOYEE_PII_UNMASK_VIEW))
                .thenReturn(List.of());
        assertThat(rbac.mayViewUnmaskedEmployeePii(tokenFor(CALLER_ID), TARGET_ID)).isFalse();

        when(assignmentRepository.findActiveAssignmentsGrantingPermission(CALLER_ID, RbacPermission.EMPLOYEE_PII_UNMASK_VIEW))
                .thenReturn(List.of(assignmentWithScope(ScopeType.OFFICE)));
        assertThat(rbac.mayViewUnmaskedEmployeePii(tokenFor(CALLER_ID), TARGET_ID)).isTrue();

        targetAt(subNorth2);
        assertThat(rbac.mayViewUnmaskedEmployeePii(tokenFor(CALLER_ID), TARGET_ID))
                .as("office-scoped permission does not reach a sibling office").isFalse();
    }
}
