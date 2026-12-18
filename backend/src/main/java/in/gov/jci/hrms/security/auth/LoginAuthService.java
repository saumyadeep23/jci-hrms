package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.exception.ConcurrentSessionException;
import in.gov.jci.hrms.exception.InvalidCredentialsException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.LocalJwtMinter;
import in.gov.jci.hrms.security.onboarding.OfficialEmailValidator;
import in.gov.jci.hrms.service.EmailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * POST /api/auth/login. Every rejection path (unknown email, wrong password, non-ACTIVE account,
 * locked account, no credential set up yet) throws the exact same {@link InvalidCredentialsException}
 * with the exact same message - callers must never be able to distinguish "no such account" from
 * "wrong password" from "locked" (ONBOARDING/AUTH requirement: authentication failures are
 * generic - see VAPT_READINESS_REPORT.md RVAPT-H1 for why the lockout path below must not change
 * this response). The one deliberate exception is {@link ConcurrentSessionException}: by the time
 * that check runs, the caller has already proven they know the password, so naming the real
 * reason leaks nothing an attacker couldn't already infer.
 */
@Service
public class LoginAuthService {

    private final ApplicationUserRepository userRepository;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final PasswordCredentialService credentialService;
    private final LocalJwtMinter jwtMinter;
    private final AuthSessionService authSessionService;
    private final EmailService emailService;
    private final AuditLogRecorder auditLogRecorder;
    private final Duration sessionTtl;
    private final boolean concurrentSessionPolicyEnabled;
    private final int warningThreshold;
    private final int lockThreshold;
    private final Duration failureWindow;

    public LoginAuthService(ApplicationUserRepository userRepository, UserRoleAssignmentRepository assignmentRepository,
                             PasswordCredentialService credentialService, LocalJwtMinter jwtMinter,
                             AuthSessionService authSessionService, EmailService emailService, AuditLogRecorder auditLogRecorder,
                             @Value("${hrms.auth.session-ttl-hours:12}") long sessionTtlHours,
                             @Value("${hrms.auth.concurrent-session.enabled:true}") boolean concurrentSessionPolicyEnabled,
                             @Value("${hrms.auth.lockout.warning-threshold:7}") int warningThreshold,
                             @Value("${hrms.auth.lockout.lock-threshold:10}") int lockThreshold,
                             @Value("${hrms.auth.lockout.failure-window-minutes:30}") long failureWindowMinutes) {
        this.userRepository = userRepository;
        this.assignmentRepository = assignmentRepository;
        this.credentialService = credentialService;
        this.jwtMinter = jwtMinter;
        this.authSessionService = authSessionService;
        this.emailService = emailService;
        this.auditLogRecorder = auditLogRecorder;
        this.sessionTtl = Duration.ofHours(sessionTtlHours);
        this.concurrentSessionPolicyEnabled = concurrentSessionPolicyEnabled;
        this.warningThreshold = warningThreshold;
        this.lockThreshold = lockThreshold;
        this.failureWindow = Duration.ofMinutes(failureWindowMinutes);
    }

    /** employeeId is captured here (inside login()'s own transaction) rather than left for the caller to read via user.getEmployee().getId() afterwards - by the time AuthController sees this result, `user`'s persistence context has already closed, and that lazy association is no longer initializable. */
    public record LoginResult(ApplicationUser user, Long employeeId, String jwt) {
    }

    public LoginResult login(String rawEmail, String rawPassword, String clientIp, String userAgent) {
        return login(rawEmail, rawPassword, clientIp, userAgent, "Unavailable (location permission not granted)");
    }

    @Transactional
    public LoginResult login(String rawEmail, String rawPassword, String clientIp, String userAgent, String deviceLocation) {
        if (rawEmail == null || rawPassword == null || rawPassword.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);
        ApplicationUser user = userRepository.findByUsername(normalizedEmail).orElse(null);
        // Unknown email: nothing to touch, nothing to audit - any per-account side effect here
        // would itself be an account-enumeration oracle. A LOCKED (or otherwise non-ACTIVE)
        // account falls into this same generic rejection too - see class javadoc.
        if (user == null || user.getStatus() != UserAccountStatus.ACTIVE) {
            throw new InvalidCredentialsException();
        }
        if(user.getEmployee().isExternalOfficer() && !user.getEmployee().hasExternalReimbursementAccess(in.gov.jci.hrms.service.ExternalOfficerService.today()))
            throw new InvalidCredentialsException();
        // Password is passed through byte-for-byte - never trimmed or case-normalized (unlike the email above).
        if (!credentialService.verify(user.getId(), rawPassword)) {
            handleFailedAttempt(user, clientIp);
            throw new InvalidCredentialsException();
        }
        if (!jwtMinter.isAvailable()) {
            // A configuration/deployment problem (OIDC mode with no external IdP session to fall back
            // on), not a credentials problem - still 401 via the same generic exception rather than
            // leaking backend config state through a different status/message.
            throw new InvalidCredentialsException();
        }

        // Credentials are valid from here on - the concurrent-session check only ever applies now
        // (never for a failed attempt - see class javadoc and requirement: "do not send this email
        // for incorrect credentials").
        if (concurrentSessionPolicyEnabled && authSessionService.findActiveSession(user.getId()).isPresent()) {
            rejectConcurrentLogin(user, clientIp, userAgent, deviceLocation);
            throw new ConcurrentSessionException();
        }

        user.recordSuccessfulLogin();
        Set<String> roleCodes = assignmentRepository.findByUser_IdAndRevokedAtIsNull(user.getId()).stream()
                .map(a -> a.getRoleCode())
                .collect(Collectors.toSet());
        Long employeeId = user.getEmployee().getId();

        String sessionTokenId = UUID.randomUUID().toString();
        AuthSession session;
        try {
            session = authSessionService.createSession(user, sessionTokenId, sessionTtl, clientIp, userAgent, concurrentSessionPolicyEnabled);
        } catch (ConcurrentSessionException e) {
            // Lost a genuine race against another request that created the active session first -
            // the up-front check above missed it only because neither request had committed yet.
            rejectConcurrentLogin(user, clientIp, userAgent, deviceLocation);
            throw e;
        }
        String jwt = jwtMinter.mint(user.getUsername(), employeeId, roleCodes, sessionTtl, sessionTokenId);
        return new LoginResult(user, employeeId, jwt);
    }

    public Duration sessionTtl() {
        return sessionTtl;
    }

    private void handleFailedAttempt(ApplicationUser user, String clientIp) {
        Instant now = Instant.now();
        ApplicationUser.FailedLoginOutcome outcome =
                user.recordFailedLoginAttempt(now, failureWindow, warningThreshold, lockThreshold);

        auditLogRecorder.recordAs(user.getUsername(), "ApplicationUser", user.getId(), AuditAction.UPDATE, null,
                Map.of("event", "LOGIN_FAILURE", "failedAttempts", user.getFailedLoginAttempts(), "ipAddress", safe(clientIp)));

        switch (outcome) {
            case WARNING_THRESHOLD_REACHED -> {
                int remaining = Math.max(0, lockThreshold - user.getFailedLoginAttempts());
                sendEmailIfPossible(user, LoginSecurityEmails.failedAttemptWarning(now, clientIp, remaining));
                auditLogRecorder.recordAs(user.getUsername(), "ApplicationUser", user.getId(), AuditAction.UPDATE, null,
                        Map.of("event", "LOGIN_WARNING_SENT", "failedAttempts", user.getFailedLoginAttempts(), "ipAddress", safe(clientIp)));
            }
            case LOCKED -> {
                authSessionService.revokeActiveSession(user.getId(), user.getUsername(), "ACCOUNT_LOCKED");
                user.invalidateTokensIssuedBefore(now);
                sendEmailIfPossible(user, LoginSecurityEmails.accountLocked(now));
                auditLogRecorder.recordAs(user.getUsername(), "ApplicationUser", user.getId(), AuditAction.UPDATE, null,
                        Map.of("event", "ACCOUNT_LOCKED", "lockedAt", now.toString(), "ipAddress", safe(clientIp)));
            }
            case NONE -> {
                // Plain LOGIN_FAILURE above is the only audit event for this attempt.
            }
        }
    }

    private void rejectConcurrentLogin(ApplicationUser user, String clientIp, String userAgent, String deviceLocation) {
        sendEmailIfPossible(user, LoginSecurityEmails.concurrentSessionAttempt(Instant.now(), clientIp, deviceLocation, userAgent));
        authSessionService.findActiveSession(user.getId()).ifPresent(existing ->
                auditLogRecorder.recordAs(user.getUsername(), "AuthSession", existing.getId(), AuditAction.UPDATE, null,
                        Map.of("event", "CONCURRENT_LOGIN_REJECTED", "ipAddress", safe(clientIp), "userAgent", safe(userAgent))));
    }

    private void sendEmailIfPossible(ApplicationUser user, LoginSecurityEmails.Content content) {
        String officialEmail = user.getEmployee().getOfficialEmail();
        if (OfficialEmailValidator.validate(officialEmail) == OfficialEmailValidator.Result.VALID || user.getEmployee().isVerifiedExternalOfficialEmail(officialEmail)) {
            emailService.send(officialEmail, content.subject(), content.html());
        }
    }

    private static String safe(String value) {
        return value == null ? "unknown" : value;
    }

    /**
     * VAPT remediation (RVAPT-H4): called on logout to make a captured token stop working immediately instead of riding out its remaining TTL - see TokenValidAfterValidator. Also revokes this user's active session row (V248). No-op if the username does not resolve to a real account.
     */
    @Transactional
    public void invalidateActiveSessions(String username) {
        invalidateActiveSessions(username, "LOGOUT");
    }

    /** Same as the single-argument overload, with an explicit reason recorded on the revoked session (LOGOUT, PASSWORD_RESET, ACCOUNT_LOCKED, ADMIN_FORCED, ...). */
    @Transactional
    public void invalidateActiveSessions(String username, String reason) {
        if (username == null) {
            return;
        }
        userRepository.findByUsername(username.trim().toLowerCase(Locale.ROOT)).ifPresent(user -> {
            user.invalidateTokensIssuedBefore(Instant.now());
            authSessionService.revokeActiveSession(user.getId(), user.getUsername(), reason);
        });
    }
}
