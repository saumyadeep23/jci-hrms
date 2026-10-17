package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.CurrentUserResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** GET /api/auth/me's core mapping - DB-backed, never derived from a JWT claim. */
@ExtendWith(MockitoExtension.class)
class CurrentUserResponseFactoryTest {

    @Mock private ApplicationUserRepository userRepository;
    @Mock private UserRoleAssignmentRepository assignmentRepository;

    private CurrentUserResponseFactory factory;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        factory = new CurrentUserResponseFactory(userRepository, assignmentRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    @Test
    void build_employee8WithUserAndSystemAdmin_reflectsBothRolesAndTheirScopes_noFinancialPermission() {
        UserRoleAssignment userRole = new UserRoleAssignment(user, "USER", ScopeType.SELF, null, null);
        UserRoleAssignment adminRole = new UserRoleAssignment(user, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null, null);
        when(userRepository.findByEmployee_Id(8L)).thenReturn(Optional.of(user));
        when(assignmentRepository.findByUser_IdAndRevokedAtIsNull(1L)).thenReturn(List.of(userRole, adminRole));
        when(assignmentRepository.findDistinctPermissionCodesForEmployee(8L))
                .thenReturn(List.of("USER_VIEW", "USER_PROVISION", "USER_INVITE", "USER_ROLE_ASSIGN", "EMPLOYEE_SELF_VIEW"));

        CurrentUserResponse response = factory.buildForEmployee(8L);

        assertThat(response.employeeId()).isEqualTo(8L);
        assertThat(response.userId()).isEqualTo(1L).isNotEqualTo(response.employeeId());
        assertThat(response.employeeCode()).isEqualTo("EMP-008");
        assertThat(response.officialEmail()).isEqualTo("saumyadeep@jcimail.in");
        assertThat(response.roles()).containsExactlyInAnyOrder("USER", "SYSTEM_ADMIN");
        assertThat(response.scopes()).extracting(CurrentUserResponse.ScopeSummary::roleCode)
                .containsExactlyInAnyOrder("USER", "SYSTEM_ADMIN");
        assertThat(response.permissions()).contains("USER_VIEW", "USER_ROLE_ASSIGN");
        // SEC-010: SYSTEM_ADMIN never implies financial/business authority.
        assertThat(response.permissions()).noneMatch(p -> p.startsWith("CPF_") || p.startsWith("PAYROLL_")
                || p.startsWith("DISBURSEMENT_") || p.startsWith("JCIECCS_"));
    }
}
