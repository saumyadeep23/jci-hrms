package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Duration;
import java.time.Instant;

/**
 * The HRMS application identity for an employee (RBAC_SECURITY_REQUIREMENTS.md /
 * ONBOARDING_SECURITY_REQUIREMENTS.md). At most one row per employee (DB-unique employee_id, V94).
 * Authentication credentials may eventually be owned by an external IdP (identityProvider/
 * identitySubject) - this table owns the employee mapping, account lifecycle, and (via
 * UserRoleAssignment) authorization, not the credential itself.
 */
@Entity
@Table(name = "application_users")
public class ApplicationUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false, unique = true)
    private Employee employee;

    @Column(name = "username", nullable = false, unique = true, length = 255)
    private String username;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30, columnDefinition = "VARCHAR")
    private UserAccountStatus status = UserAccountStatus.PENDING_INVITATION;

    @Column(name = "identity_provider", length = 60)
    private String identityProvider;

    @Column(name = "identity_subject", length = 255)
    private String identitySubject;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    /** Consecutive failed login attempts within the current rolling window. Reset to 0 on a successful login, on a window expiry, or on unlock - see recordFailedLoginAttempt/recordSuccessfulLogin/unlock. */
    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts = 0;

    /** Anchors the rolling failure-count window (hrms.auth.lockout.failure-window-minutes) - a failure older than this plus the window no longer counts toward the warning/lock thresholds. */
    @Column(name = "failed_attempts_window_started_at")
    private Instant failedAttemptsWindowStartedAt;

    /** Set the one time the 7th-consecutive-failure warning email is sent for the current streak, so a later 8th/9th failure does not resend it. Cleared on success/window-expiry/unlock. */
    @Column(name = "warning_email_sent_at")
    private Instant warningEmailSentAt;

    /** When this account was locked (10th consecutive failure, or an administrator action) - see LoginAuthService/AdminAccountSecurityController. Cleared on unlock. */
    @Column(name = "locked_at")
    private Instant lockedAt;

    /** VAPT remediation (RVAPT-H4): any JWT issued before this instant is rejected by TokenValidAfterValidator even if otherwise unexpired - this is what makes logout actually invalidate a captured token instead of only clearing the browser's cookie. */
    @Column(name = "token_valid_after")
    private Instant tokenValidAfter;

    protected ApplicationUser() {
    }

    public ApplicationUser(Employee employee, String username) {
        this.employee = employee;
        this.username = username;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getUsername() {
        return username;
    }

    public UserAccountStatus getStatus() {
        return status;
    }

    public void setStatus(UserAccountStatus status) {
        this.status = status;
    }

    public String getIdentityProvider() {
        return identityProvider;
    }

    public void setIdentityProvider(String identityProvider) {
        this.identityProvider = identityProvider;
    }

    public String getIdentitySubject() {
        return identitySubject;
    }

    public void setIdentitySubject(String identitySubject) {
        this.identitySubject = identitySubject;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public Instant getTokenValidAfter() {
        return tokenValidAfter;
    }

    /** What the caller (LoginAuthService) must do as a result of this failed attempt - see recordFailedLoginAttempt. */
    public enum FailedLoginOutcome {
        /** Below the warning threshold, or the warning for this streak was already sent. */
        NONE,
        /** Exactly the warning threshold reached for the first time this streak - send the warning email. */
        WARNING_THRESHOLD_REACHED,
        /** Lock threshold reached - account is now LOCKED; revoke sessions and send the lock email. */
        LOCKED
    }

    /**
     * Called on every failed password check for an otherwise-ACTIVE account. Counts consecutive
     * failures within a rolling window anchored at the first failure of the current streak: a
     * failure more than {@code window} after that anchor starts a fresh streak (and a fresh
     * warning-email eligibility) rather than accumulating indefinitely. Same generic
     * InvalidCredentialsException is thrown by the caller either way - see LoginAuthService's
     * class javadoc for why this must never surface a distinct "locked" response.
     */
    public FailedLoginOutcome recordFailedLoginAttempt(Instant now, Duration window, int warningThreshold, int lockThreshold) {
        if (failedAttemptsWindowStartedAt == null || now.isAfter(failedAttemptsWindowStartedAt.plus(window))) {
            failedLoginAttempts = 0;
            failedAttemptsWindowStartedAt = now;
            warningEmailSentAt = null;
        }
        failedLoginAttempts = failedLoginAttempts + 1;
        if (failedLoginAttempts >= lockThreshold) {
            status = UserAccountStatus.LOCKED;
            lockedAt = now;
            return FailedLoginOutcome.LOCKED;
        }
        if (failedLoginAttempts >= warningThreshold && warningEmailSentAt == null) {
            warningEmailSentAt = now;
            return FailedLoginOutcome.WARNING_THRESHOLD_REACHED;
        }
        return FailedLoginOutcome.NONE;
    }

    public void recordSuccessfulLogin() {
        failedLoginAttempts = 0;
        failedAttemptsWindowStartedAt = null;
        warningEmailSentAt = null;
    }

    /** Restores login access after a lockout - via either the password-reset workflow or an explicit administrator action. See PasswordSetupCompletionService / AdminAccountSecurityController. */
    public void unlock() {
        status = UserAccountStatus.ACTIVE;
        failedLoginAttempts = 0;
        failedAttemptsWindowStartedAt = null;
        warningEmailSentAt = null;
        lockedAt = null;
    }

    /** Any token issued before `now` stops being accepted - see TokenValidAfterValidator. */
    public void invalidateTokensIssuedBefore(Instant now) {
        tokenValidAfter = now;
    }
}
