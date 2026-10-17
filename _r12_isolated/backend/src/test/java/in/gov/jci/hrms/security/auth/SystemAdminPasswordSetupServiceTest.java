package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.security.onboarding.SystemAdminBootstrapService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Employee 8's initial credential setup: this class never touches UserRoleAssignment/
 * ApplicationUser.status (it doesn't even depend on UserRoleAssignmentRepository) - RBAC
 * preservation is structural, not just tested by omission.
 */
@ExtendWith(MockitoExtension.class)
class SystemAdminPasswordSetupServiceTest {

    @Mock private SystemAdminBootstrapService bootstrapService;
    @Mock private ApplicationUserRepository userRepository;
    @Mock private InitialPasswordSetupService initialPasswordSetupService;

    private SystemAdminPasswordSetupService service;

    @BeforeEach
    void setUp() {
        service = new SystemAdminPasswordSetupService(bootstrapService, userRepository, initialPasswordSetupService);
    }

    @Test
    void ensureInitialPasswordSetupEmailSent_callsBootstrapFirst_thenIssuesForThatEmployeesUser() {
        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        ApplicationUser user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        user.setStatus(UserAccountStatus.ACTIVE);
        when(userRepository.findByEmployee_Id(8L)).thenReturn(Optional.of(user));
        when(initialPasswordSetupService.issueIfEligible(user, null, false)).thenReturn(InitialPasswordSetupService.Outcome.SENT);

        service.ensureInitialPasswordSetupEmailSent(8L);

        verify(bootstrapService).ensureBootstrapAdmin(8L);
        verify(initialPasswordSetupService).issueIfEligible(user, null, false);
    }

    @Test
    void forceReissue_true_passedThroughToInitialPasswordSetupService() {
        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        ApplicationUser user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        user.setStatus(UserAccountStatus.ACTIVE);
        when(userRepository.findByEmployee_Id(8L)).thenReturn(Optional.of(user));
        when(initialPasswordSetupService.issueIfEligible(user, null, true)).thenReturn(InitialPasswordSetupService.Outcome.SENT);

        service.ensureInitialPasswordSetupEmailSent(8L, true);

        verify(initialPasswordSetupService).issueIfEligible(user, null, true);
    }

    @Test
    void noApplicationUserAfterBootstrap_doesNotCallIssuance_neverThrows() {
        when(userRepository.findByEmployee_Id(8L)).thenReturn(Optional.empty());

        service.ensureInitialPasswordSetupEmailSent(8L);

        verify(bootstrapService).ensureBootstrapAdmin(8L);
        verify(initialPasswordSetupService, never()).issueIfEligible(any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }
}
