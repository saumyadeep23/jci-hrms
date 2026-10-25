package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.AuthSessionStatus;
import in.gov.jci.hrms.exception.ConcurrentSessionException;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Owns the single-active-session invariant's server-side bookkeeping (V248's auth_sessions
 * table) - see AuthSession's own javadoc for why a stateless JWT resource server still needs
 * this. LoginAuthService is the only caller that creates sessions; logout, the automatic
 * inactivity timeout (which simply calls the same POST /api/auth/logout), password reset, an
 * account lock, and an administrator-forced logout all funnel through revokeActiveSession here.
 */
@Service
public class AuthSessionService {

    /** Matches auth_sessions.user_agent's column width - a User-Agent header has no standard length cap and must never fail the INSERT. */
    private static final int USER_AGENT_MAX_LENGTH = 500;

    private final AuthSessionRepository sessionRepository;
    private final AuditLogRecorder auditLogRecorder;
    private final Duration browserCloseGrace;

    public AuthSessionService(AuthSessionRepository sessionRepository, AuditLogRecorder auditLogRecorder) {
        this(sessionRepository, auditLogRecorder, 2);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuthSessionService(AuthSessionRepository sessionRepository, AuditLogRecorder auditLogRecorder,
                              @org.springframework.beans.factory.annotation.Value("${hrms.auth.browser-close-grace-minutes:2}") long browserCloseGraceMinutes) {
        this.sessionRepository = sessionRepository;
        this.auditLogRecorder = auditLogRecorder;
        this.browserCloseGrace = Duration.ofMinutes(browserCloseGraceMinutes);
    }

    /**
     * A stale browser heartbeat must be revoked and committed before LoginAuthService attempts
     * to create a replacement session.  The replacement insert runs in its own transaction to
     * preserve the database race guard; joining the caller's login transaction here would leave
     * the old ACTIVE row visible to that insert and falsely report a concurrent session.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<AuthSession> findActiveSession(Long userId) {
        return sessionRepository.findByUser_IdAndStatus(userId, AuthSessionStatus.ACTIVE).filter(session -> {
            if (session.isActiveAt(Instant.now(), browserCloseGrace)) return true;
            revoke(session, "BROWSER_HEARTBEAT_EXPIRED");
            return false;
        });
    }

    /**
     * Creates the new ACTIVE session row. {@code concurrentSessionPolicyEnabled=false} (an
     * explicit operational kill-switch, not the normal path) revokes any existing active session
     * first instead of trying to create a second one - the database's own partial unique index
     * would reject a second ACTIVE row for the same user regardless of the flag, so "disabled"
     * means "the newest login always wins", never "more than one session can be active".
     *
     * @throws ConcurrentSessionException if another request won the race to create this user's
     *         active session first (the database unique-index violation translated into the same
     *         domain exception LoginAuthService's own up-front check throws - see its javadoc).
     *         REQUIRES_NEW (its own physical transaction, not the caller's): a unique-constraint
     *         violation poisons the whole enclosing Postgres transaction until rollback, so this
     *         must not share LoginAuthService.login()'s transaction - its own catch block there
     *         still needs to run further queries (e.g. lazily loading the employee's email) after
     *         this fails, which a shared, now-aborted transaction would also reject.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuthSession createSession(ApplicationUser user, String sessionTokenId, Duration ttl,
                                      String ipAddress, String userAgent, boolean concurrentSessionPolicyEnabled) {
        if (!concurrentSessionPolicyEnabled) {
            findActiveSession(user.getId()).ifPresent(existing -> revoke(existing, "SUPERSEDED_BY_NEW_LOGIN"));
        }
        Instant now = Instant.now();
        AuthSession session = new AuthSession(user, sessionTokenId, now, now.plus(ttl), ipAddress, truncate(userAgent));
        try {
            session = sessionRepository.save(session);
        } catch (DataIntegrityViolationException e) {
            throw new ConcurrentSessionException();
        }
        auditLogRecorder.recordAs(user.getUsername(), "AuthSession", session.getId(), AuditAction.CREATE, null,
                Map.of("event", "LOGIN_SUCCESS", "ipAddress", safe(ipAddress), "userAgent", safe(userAgent)));
        return session;
    }

    /** No-op if the user has no active session - callers (logout with nothing to invalidate, locking an already-locked account, ...) need not check first. */
    @Transactional
    public void revokeActiveSession(Long userId, String actingUsername, String reason) {
        findActiveSession(userId).ifPresent(session -> revokeAs(session, actingUsername, reason));
    }

    private void revoke(AuthSession session, String reason) {
        revokeAs(session, session.getUser().getUsername(), reason);
    }

    private void revokeAs(AuthSession session, String actingUsername, String reason) {
        session.revoke(Instant.now(), reason);
        auditLogRecorder.recordAs(actingUsername, "AuthSession", session.getId(), AuditAction.UPDATE, null,
                Map.of("event", "SESSION_REVOKED", "reason", reason));
    }

    private static String safe(String value) {
        return value == null ? "unknown" : value;
    }

    private static String truncate(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return userAgent.length() > USER_AGENT_MAX_LENGTH ? userAgent.substring(0, USER_AGENT_MAX_LENGTH) : userAgent;
    }
}
