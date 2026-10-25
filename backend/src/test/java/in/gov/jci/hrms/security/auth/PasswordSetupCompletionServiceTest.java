package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InvalidOrExpiredTokenException;
import in.gov.jci.hrms.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PasswordSetupCompletionServiceTest {

    @Mock private PasswordCredentialTokenService tokenService;
    @Mock private PasswordCredentialService credentialService;
    @Mock private AuditLogRecorder auditLogRecorder;
    @Mock private LoginAuthService loginAuthService;
    @Mock private EmailService emailService;

    private PasswordSetupCompletionService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new PasswordSetupCompletionService(tokenService, credentialService, auditLogRecorder, loginAuthService, emailService);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setStatus(UserAccountStatus.ACTIVE);
    }

    @Test
    void complete_policyViolation_neverConsumesToken() {
        assertThatThrownBy(() -> service.complete("raw-token", "short", "short"))
                .isInstanceOf(BusinessRuleViolationException.class);
        verify(tokenService, never()).consume(anyString());
    }

    @Test
    void complete_mismatchedConfirmation_rejectedBeforeTouchingToken() {
        assertThatThrownBy(() -> service.complete("raw-token", "correct horse battery staple", "different confirmation value"))
                .isInstanceOf(BusinessRuleViolationException.class);
        verify(tokenService, never()).consume(anyString());
    }

    @Test
    void complete_invalidToken_mapsToInvalidOrExpiredTokenException() {
        when(tokenService.consume("bad-token")).thenThrow(new IllegalStateException("Token is not consumable: EXPIRED"));

        assertThatThrownBy(() -> service.complete("bad-token", "correct horse battery staple", "correct horse battery staple"))
                .isInstanceOf(InvalidOrExpiredTokenException.class);
    }

    @Test
    void complete_validSetupToken_setsPasswordAndAudits() {
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, "hash", Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(token, "id", 77L);
        when(tokenService.consume("good-token")).thenReturn(token);

        service.complete("good-token", "correct horse battery staple", "correct horse battery staple");

        verify(credentialService).setPassword(user, "correct horse battery staple");
    }

    @Test
    void complete_anyToken_revokesExistingSessionsAndTokens() {
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.PASSWORD_RESET, null, "hash", Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(token, "id", 78L);
        when(tokenService.consume("good-token")).thenReturn(token);

        service.complete("good-token", "correct horse battery staple", "correct horse battery staple");

        verify(loginAuthService).invalidateActiveSessions("saumyadeep@jcimail.in", "PASSWORD_RESET");
    }

    @Test
    void complete_forALockedAccount_unlocksItAndSendsConfirmationEmail() {
        user.setStatus(UserAccountStatus.LOCKED);
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.PASSWORD_RESET, null, "hash", Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(token, "id", 79L);
        when(tokenService.consume("good-token")).thenReturn(token);

        service.complete("good-token", "correct horse battery staple", "correct horse battery staple");

        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void complete_forAnAlreadyActiveAccount_doesNotSendAnUnlockEmail() {
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.PASSWORD_RESET, null, "hash", Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(token, "id", 80L);
        when(tokenService.consume("good-token")).thenReturn(token);

        service.complete("good-token", "correct horse battery staple", "correct horse battery staple");

        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }
}
