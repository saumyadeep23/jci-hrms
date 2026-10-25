package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.ConcurrentSessionException;
import in.gov.jci.hrms.exception.InvalidCredentialsException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.LocalJwtMinter;
import in.gov.jci.hrms.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** POST /api/auth/login: every rejection reason must produce the identical InvalidCredentialsException - except ConcurrentSessionException, which is deliberately distinct (see its own javadoc). */
@ExtendWith(MockitoExtension.class)
class LoginAuthServiceTest {

    @Mock private ApplicationUserRepository userRepository;
    @Mock private UserRoleAssignmentRepository assignmentRepository;
    @Mock private PasswordCredentialService credentialService;
    @Mock private LocalJwtMinter jwtMinter;
    @Mock private AuthSessionService authSessionService;
    @Mock private EmailService emailService;
    @Mock private AuditLogRecorder auditLogRecorder;

    private LoginAuthService service;
    private ApplicationUser user;

    private static final String IP = "10.1.2.3";
    private static final String USER_AGENT = "Mozilla/5.0 (Test)";

    @BeforeEach
    void setUp() {
        service = newService(true, 7, 10, 30);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setStatus(UserAccountStatus.ACTIVE);
    }

    private LoginAuthService newService(boolean concurrentSessionPolicyEnabled, int warningThreshold, int lockThreshold, long failureWindowMinutes) {
        return new LoginAuthService(userRepository, assignmentRepository, credentialService, jwtMinter,
                authSessionService, emailService, auditLogRecorder,
                12, concurrentSessionPolicyEnabled, warningThreshold, lockThreshold, failureWindowMinutes);
    }

    private void stubSuccessfulAuth() {
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        lenient().when(assignmentRepository.findByUser_IdAndRevokedAtIsNull(1L)).thenReturn(List.of());
        lenient().when(jwtMinter.isAvailable()).thenReturn(true);
        lenient().when(jwtMinter.mint(anyString(), anyLong(), any(), any(Duration.class), anyString())).thenReturn("jwt");
        lenient().when(authSessionService.createSession(any(), anyString(), any(Duration.class), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenAnswer(invocation -> {
                    AuthSession session = new AuthSession(user, invocation.getArgument(1), Instant.now(), Instant.now().plusSeconds(3600), IP, USER_AGENT);
                    ReflectionTestUtils.setField(session, "id", 99L);
                    return session;
                });
    }

    // --------------------------------------------------------------------------- basic rejection paths (unchanged generic-response behavior)

    @Test
    void login_unknownEmail_throwsInvalidCredentials_enumerationSafe() {
        when(userRepository.findByUsername("nobody@jcimail.in")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("nobody@jcimail.in", "whatever-password-here", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");

        // Enumeration-safety: an unknown username must leave no trace that would let a caller
        // distinguish it from a known one - no email, no audit entry, no counter anywhere.
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(auditLogRecorder, never()).recordAs(any(), any(), any(), any(), any(), any());
    }

    @Test
    void login_wrongPassword_throwsIdenticalExceptionAsUnknownEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong-password")).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong-password", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");
    }

    @Test
    void login_inactiveAccount_throwsInvalidCredentials_withoutCheckingPassword() {
        user.setStatus(UserAccountStatus.DISABLED);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "any-password-value", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(credentialService, never()).verify(anyLong(), anyString());
    }

    @Test
    void login_lockedAccount_cannotAuthenticate_evenWithTheCorrectPassword() {
        user.setStatus(UserAccountStatus.LOCKED);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");
        verify(credentialService, never()).verify(anyLong(), anyString());
    }

    @Test
    void login_accountActiveAfterUnlock_succeedsAgain() {
        user.setStatus(UserAccountStatus.LOCKED);
        user.unlock();
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        stubSuccessfulAuth();

        LoginAuthService.LoginResult result = service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT);

        assertThat(result.jwt()).isEqualTo("jwt");
    }

    @Test
    void login_correctPassword_mintsJwtWithEmployeeIdAndRoles() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        UserRoleAssignment assignment = new UserRoleAssignment(user, "SYSTEM_ADMIN", in.gov.jci.hrms.entity.ScopeType.ALL_JCI, null, null);
        when(assignmentRepository.findByUser_IdAndRevokedAtIsNull(1L)).thenReturn(List.of(assignment));
        when(jwtMinter.isAvailable()).thenReturn(true);
        when(jwtMinter.mint(eq("saumyadeep@jcimail.in"), eq(8L), any(), any(Duration.class), anyString())).thenReturn("signed.jwt.token");
        when(authSessionService.createSession(eq(user), anyString(), any(Duration.class), eq(IP), eq(USER_AGENT), eq(true)))
                .thenAnswer(invocation -> {
                    AuthSession session = new AuthSession(user, invocation.getArgument(1), Instant.now(), Instant.now().plusSeconds(3600), IP, USER_AGENT);
                    ReflectionTestUtils.setField(session, "id", 99L);
                    return session;
                });

        LoginAuthService.LoginResult result = service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT);

        assertThat(result.jwt()).isEqualTo("signed.jwt.token");
        assertThat(result.user()).isSameAs(user);
        assertThat(result.employeeId()).isEqualTo(8L);
    }

    @Test
    void login_jwtMinterUnavailable_throwsInvalidCredentials_notAnInternalError() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        when(jwtMinter.isAvailable()).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_emailIsTrimmedAndLowercasedBeforeLookup() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        stubSuccessfulAuth();

        service.login("  SaumyaDeep@JCIMail.IN  ", "correct horse battery staple", IP, USER_AGENT);

        verify(userRepository).findByUsername("saumyadeep@jcimail.in");
    }

    @Test
    void login_passwordIsNeverTrimmedOrNormalized() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(eq(1L), anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "  padded password  ", IP, USER_AGENT))
                .isInstanceOf(InvalidCredentialsException.class);

        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        verify(credentialService).verify(eq(1L), passwordCaptor.capture());
        assertThat(passwordCaptor.getValue()).isEqualTo("  padded password  ");
    }

    // --------------------------------------------------------------------------- failed-login protection (7th warning / 10th lock, rolling window)

    @Test
    void login_successfulLogin_resetsFailedAttemptCounter() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);
        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);
        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);

        stubSuccessfulAuth();
        service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT);

        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
    }

    @Test
    void login_seventhConsecutiveFailure_sendsExactlyOneWarningEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);

        for (int attempt = 1; attempt <= 6; attempt++) {
            assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);
        }
        verify(emailService, never()).send(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getFailedLoginAttempts()).isEqualTo(7);
        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
        verify(emailService, org.mockito.Mockito.times(1)).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void login_eighthAndNinthFailures_doNotResendTheWarningEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);

        for (int attempt = 1; attempt <= 9; attempt++) {
            assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);
        }

        assertThat(user.getFailedLoginAttempts()).isEqualTo(9);
        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
        verify(emailService, org.mockito.Mockito.times(1)).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void login_tenthConsecutiveFailure_locksAccountRevokesSessionsAndSendsOneLockEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);

        for (int attempt = 1; attempt <= 9; attempt++) {
            assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);
        }
        verify(emailService, org.mockito.Mockito.times(1)).send(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);

        assertThat(user.getStatus()).isEqualTo(UserAccountStatus.LOCKED);
        assertThat(user.getLockedAt()).isNotNull();
        assertThat(user.getTokenValidAfter()).isNotNull();
        verify(authSessionService).revokeActiveSession(1L, "saumyadeep@jcimail.in", "ACCOUNT_LOCKED");
        // One warning email (7th attempt) + one lock email (10th attempt) - never a second warning.
        verify(emailService, org.mockito.Mockito.times(2)).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void login_failureOlderThanTheWindow_startsAFreshStreakInsteadOfAccumulating() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);
        Instant longAgo = Instant.now().minus(Duration.ofMinutes(45));
        user.recordFailedLoginAttempt(longAgo, Duration.ofMinutes(30), 7, 10);
        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);

        // The stale attempt (45 minutes old, outside the 30-minute window) does not count - this
        // is attempt 1 of a fresh streak, not attempt 2.
        assertThat(user.getFailedLoginAttempts()).isEqualTo(1);
    }

    @Test
    void login_wrongPassword_doesNotTriggerTheConcurrentSessionCheckOrEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong")).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong", IP, USER_AGENT)).isInstanceOf(InvalidCredentialsException.class);

        verify(authSessionService, never()).findActiveSession(anyLong());
        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }

    // --------------------------------------------------------------------------- single-active-session policy

    @Test
    void login_secondValidLoginWhileSessionActive_throwsConcurrentSessionException_andSendsEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        when(jwtMinter.isAvailable()).thenReturn(true);
        AuthSession existing = new AuthSession(user, "jti-existing", Instant.now(), Instant.now().plusSeconds(3600), "10.9.9.9", "old-device");
        ReflectionTestUtils.setField(existing, "id", 55L);
        when(authSessionService.findActiveSession(1L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT))
                .isInstanceOf(ConcurrentSessionException.class)
                .hasMessageContaining("already have an active session");

        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
        verify(auditLogRecorder).recordAs(eq("saumyadeep@jcimail.in"), eq("AuthSession"), eq(55L), eq(in.gov.jci.hrms.entity.AuditAction.UPDATE), any(), any());
        verify(jwtMinter, never()).mint(anyString(), anyLong(), any(), any(Duration.class), anyString());
    }

    @Test
    void login_databaseRaceLossOnSessionCreation_alsoThrowsConcurrentSessionException_andSendsEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        when(jwtMinter.isAvailable()).thenReturn(true);
        when(authSessionService.findActiveSession(1L)).thenReturn(Optional.empty());
        when(authSessionService.createSession(any(), anyString(), any(Duration.class), any(), any(), eq(true)))
                .thenThrow(new ConcurrentSessionException());

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT))
                .isInstanceOf(ConcurrentSessionException.class);

        verify(emailService).send(eq("saumyadeep@jcimail.in"), anyString(), anyString());
    }

    @Test
    void login_concurrentSessionPolicyDisabled_doesNotBlockASecondLogin() {
        service = newService(false, 7, 10, 30);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        stubSuccessfulAuth();

        LoginAuthService.LoginResult result = service.login("saumyadeep@jcimail.in", "correct horse battery staple", IP, USER_AGENT);

        assertThat(result.jwt()).isEqualTo("jwt");
        verify(authSessionService, never()).findActiveSession(anyLong());
    }

    // --------------------------------------------------------------------------- VAPT remediation (RVAPT-H4): logout invalidation + session revocation

    @Test
    void invalidateActiveSessions_setsTokenValidAfterAndRevokesTheActiveSession() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        assertThat(user.getTokenValidAfter()).isNull();

        service.invalidateActiveSessions("saumyadeep@jcimail.in");

        assertThat(user.getTokenValidAfter()).isNotNull().isBeforeOrEqualTo(Instant.now());
        verify(authSessionService).revokeActiveSession(1L, "saumyadeep@jcimail.in", "LOGOUT");
    }

    @Test
    void invalidateActiveSessions_normalizesUsernameTheSameWayLoginDoes() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        service.invalidateActiveSessions("  SaumyaDeep@JCIMail.IN  ");

        verify(userRepository).findByUsername("saumyadeep@jcimail.in");
    }

    @Test
    void invalidateActiveSessions_unresolvableUsername_isANoOp() {
        when(userRepository.findByUsername("nobody@jcimail.in")).thenReturn(Optional.empty());

        service.invalidateActiveSessions("nobody@jcimail.in"); // must not throw

        assertThat(user.getTokenValidAfter()).isNull();
        verify(authSessionService, never()).revokeActiveSession(anyLong(), anyString(), anyString());
    }

    @Test
    void invalidateActiveSessions_nullUsername_isANoOp() {
        service.invalidateActiveSessions(null); // e.g. logout called with no valid session cookie - must not throw
        verify(userRepository, never()).findByUsername(anyString());
    }

    @Test
    void invalidateActiveSessions_explicitReason_isPassedThroughToSessionRevocation() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        service.invalidateActiveSessions("saumyadeep@jcimail.in", "PASSWORD_RESET");

        verify(authSessionService).revokeActiveSession(1L, "saumyadeep@jcimail.in", "PASSWORD_RESET");
    }
}
