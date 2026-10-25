package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.AuthSessionStatus;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.ConcurrentSessionException;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthSessionServiceTest {

    @Mock private AuthSessionRepository sessionRepository;
    @Mock private AuditLogRecorder auditLogRecorder;

    private AuthSessionService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new AuthSessionService(sessionRepository, auditLogRecorder);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    @Test
    void createSession_persistsAnActiveRowAndAuditsLoginSuccess() {
        when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> {
            AuthSession session = invocation.getArgument(0);
            ReflectionTestUtils.setField(session, "id", 42L);
            return session;
        });

        AuthSession session = service.createSession(user, "jti-1", Duration.ofHours(12), "10.0.0.5", "Mozilla/5.0", true);

        assertThat(session.getStatus()).isEqualTo(AuthSessionStatus.ACTIVE);
        assertThat(session.getSessionTokenId()).isEqualTo("jti-1");
        verify(auditLogRecorder).recordAs("saumyadeep@jcimail.in", "AuthSession", 42L, in.gov.jci.hrms.entity.AuditAction.CREATE, null,
                java.util.Map.of("event", "LOGIN_SUCCESS", "ipAddress", "10.0.0.5", "userAgent", "Mozilla/5.0"));
    }

    @Test
    void createSession_oversizedUserAgent_isTruncatedToFitTheColumn() {
        when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        String hugeUserAgent = "A".repeat(600);

        AuthSession session = service.createSession(user, "jti-3", Duration.ofHours(12), "10.0.0.5", hugeUserAgent, true);

        assertThat(session.getUserAgent()).hasSize(500);
    }

    @Test
    void createSession_databaseRaceLoss_translatesToConcurrentSessionException() {
        when(sessionRepository.save(any(AuthSession.class))).thenThrow(new DataIntegrityViolationException("unique violation"));

        assertThatThrownBy(() -> service.createSession(user, "jti-2", Duration.ofHours(12), "10.0.0.5", "Mozilla/5.0", true))
                .isInstanceOf(ConcurrentSessionException.class);
    }

    @Test
    void createSession_policyDisabled_revokesAnyExistingActiveSessionFirstInsteadOfRejecting() {
        AuthSession existing = new AuthSession(user, "jti-old", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), "10.0.0.1", "old-agent");
        ReflectionTestUtils.setField(existing, "id", 7L);
        when(sessionRepository.findByUser_IdAndStatus(1L, AuthSessionStatus.ACTIVE)).thenReturn(Optional.of(existing));
        when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.createSession(user, "jti-new", Duration.ofHours(12), "10.0.0.5", "Mozilla/5.0", false);

        assertThat(existing.getStatus()).isEqualTo(AuthSessionStatus.REVOKED);
        assertThat(existing.getRevokedReason()).isEqualTo("SUPERSEDED_BY_NEW_LOGIN");
    }

    @Test
    void revokeActiveSession_noActiveSession_isANoOp() {
        when(sessionRepository.findByUser_IdAndStatus(1L, AuthSessionStatus.ACTIVE)).thenReturn(Optional.empty());

        service.revokeActiveSession(1L, "saumyadeep@jcimail.in", "LOGOUT");

        verify(auditLogRecorder, never()).recordAs(any(), any(), any(), any(), any(), any());
    }

    @Test
    void revokeActiveSession_existingSession_revokesAndAudits() {
        AuthSession existing = new AuthSession(user, "jti-old", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), "10.0.0.1", "old-agent");
        ReflectionTestUtils.setField(existing, "id", 9L);
        when(sessionRepository.findByUser_IdAndStatus(1L, AuthSessionStatus.ACTIVE)).thenReturn(Optional.of(existing));

        service.revokeActiveSession(1L, "saumyadeep@jcimail.in", "LOGOUT");

        assertThat(existing.getStatus()).isEqualTo(AuthSessionStatus.REVOKED);
        verify(auditLogRecorder).recordAs("saumyadeep@jcimail.in", "AuthSession", 9L, in.gov.jci.hrms.entity.AuditAction.UPDATE, null,
                java.util.Map.of("event", "SESSION_REVOKED", "reason", "LOGOUT"));
    }
}
