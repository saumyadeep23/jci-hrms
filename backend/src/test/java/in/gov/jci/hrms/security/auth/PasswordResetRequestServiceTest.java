package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.config.HrmsPublicUrlProperties;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** POST /api/public/password/forgot must behave identically (from the caller's view) whether or not the email matches an account. */
@ExtendWith(MockitoExtension.class)
class PasswordResetRequestServiceTest {

    @Mock private ApplicationUserRepository userRepository;
    @Mock private PasswordCredentialTokenService tokenService;
    @Mock private EmailService emailService;
    @Mock private AuditLogRecorder auditLogRecorder;

    private PasswordResetRequestService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new PasswordResetRequestService(userRepository, tokenService, emailService, auditLogRecorder, urls("https://hrms.example.test"));

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setStatus(UserAccountStatus.ACTIVE);
    }

    private static ApplicationUrlBuilder urls(String origin) {
        HrmsPublicUrlProperties properties = new HrmsPublicUrlProperties(new MockEnvironment());
        properties.setPublicUrl(origin);
        properties.afterPropertiesSet();
        return new ApplicationUrlBuilder(properties);
    }

    @Test
    void unknownEmail_noTokenIssued_noException() {
        when(userRepository.findByUsername("nobody@jcimail.in")).thenReturn(Optional.empty());

        service.requestReset("nobody@jcimail.in");

        verify(tokenService, never()).issue(any(), any(), any(), any());
        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void inactiveAccount_noTokenIssued() {
        user.setStatus(UserAccountStatus.DISABLED);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        service.requestReset("saumyadeep@jcimail.in");

        verify(tokenService, never()).issue(any(), any(), any(), any());
    }

    @Test
    void lockedAccount_isStillEligibleForReset_thisIsTheSelfServiceUnlockPath() {
        user.setStatus(UserAccountStatus.LOCKED);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        PasswordCredentialToken issuedEntity = new PasswordCredentialToken(user, TokenPurpose.PASSWORD_RESET, null, "hash", Instant.now().plusSeconds(86400));
        ReflectionTestUtils.setField(issuedEntity, "id", 6L);
        when(tokenService.issue(eq(user), eq(TokenPurpose.PASSWORD_RESET), eq((Long) null), eq(Duration.ofHours(24))))
                .thenReturn(new PasswordCredentialTokenService.IssuedToken(issuedEntity, "RESET-RAW-TOKEN"));

        service.requestReset("saumyadeep@jcimail.in");

        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), contains("reset-password?token=RESET-RAW-TOKEN"));
    }

    @Test
    void eligibleAccount_issuesPasswordResetTokenAndSendsEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        PasswordCredentialToken issuedEntity = new PasswordCredentialToken(user, TokenPurpose.PASSWORD_RESET, null, "hash", Instant.now().plusSeconds(86400));
        ReflectionTestUtils.setField(issuedEntity, "id", 5L);
        when(tokenService.issue(eq(user), eq(TokenPurpose.PASSWORD_RESET), eq((Long) null), eq(Duration.ofHours(24))))
                .thenReturn(new PasswordCredentialTokenService.IssuedToken(issuedEntity, "RESET-RAW-TOKEN"));

        service.requestReset("  SaumyaDeep@JCIMail.IN  ");

        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), contains("reset-password?token=RESET-RAW-TOKEN"));
    }
}
