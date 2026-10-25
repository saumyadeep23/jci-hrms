package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAccountSecurityServiceTest {

    @Mock private ApplicationUserRepository userRepository;
    @Mock private LoginAuthService loginAuthService;
    @Mock private AuditLogRecorder auditLogRecorder;
    @Mock private EmailService emailService;

    private AdminAccountSecurityService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new AdminAccountSecurityService(userRepository, loginAuthService, auditLogRecorder, emailService);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    @Test
    void unlock_lockedAccount_restoresLoginAccess_auditsWithReason_andNotifiesTheEmployee() {
        user.setStatus(UserAccountStatus.LOCKED);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        service.unlock(1L, 99L, "Employee called the help desk and confirmed identity");

        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
        verify(auditLogRecorder).record("ApplicationUser", 1L, in.gov.jci.hrms.entity.AuditAction.UPDATE, null,
                java.util.Map.of("event", "ACCOUNT_UNLOCKED", "method", "ADMIN",
                        "reason", "Employee called the help desk and confirmed identity", "unlockedByUserId", 99L));
        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void unlock_accountNotLocked_rejectsWithBusinessRuleViolation_andTouchesNothing() {
        user.setStatus(UserAccountStatus.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.unlock(1L, 99L, "some reason"))
                .isInstanceOf(BusinessRuleViolationException.class);

        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void unlock_unknownUser_throwsNotFound() {
        when(userRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.unlock(404L, 99L, "reason"))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void revokeActiveSession_delegatesToLoginAuthServiceWithAdminForcedReason() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        service.revokeActiveSession(1L);

        verify(loginAuthService).invalidateActiveSessions("saumyadeep@jcimail.in", "ADMIN_FORCED");
    }
}
