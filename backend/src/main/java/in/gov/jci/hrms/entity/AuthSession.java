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

import java.time.Instant;

/**
 * Server-side session record backing "single active session per user" (V248). The
 * sessionTokenId is the minted JWT's own "jti" claim (see LocalJwtMinter/AuthSessionValidator) -
 * this is what lets a stateless resource server still answer "is this specific session still
 * active" on every request, not just "has this user logged out since token X was issued"
 * (TokenValidAfterValidator, which remains in place alongside this as defense in depth).
 *
 * <p>At most one row per user may have status ACTIVE - enforced by a partial unique index
 * (ux_auth_sessions_one_active_per_user), not just by AuthSessionService's own check-then-insert.
 */
@Entity
@Table(name = "auth_sessions")
public class AuthSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private ApplicationUser user;

    @Column(name = "session_token_id", nullable = false, unique = true, length = 64)
    private String sessionTokenId;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason", length = 40)
    private String revokedReason;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "VARCHAR")
    private AuthSessionStatus status = AuthSessionStatus.ACTIVE;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    protected AuthSession() {
    }

    public AuthSession(ApplicationUser user, String sessionTokenId, Instant issuedAt, Instant expiresAt,
                        String ipAddress, String userAgent) {
        this.user = user;
        this.sessionTokenId = sessionTokenId;
        this.issuedAt = issuedAt;
        this.lastActivityAt = issuedAt;
        this.expiresAt = expiresAt;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    public Long getId() {
        return id;
    }

    public ApplicationUser getUser() {
        return user;
    }

    public String getSessionTokenId() {
        return sessionTokenId;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getLastActivityAt() {
        return lastActivityAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokedReason() {
        return revokedReason;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public AuthSessionStatus getStatus() {
        return status;
    }

    public boolean isActiveAt(Instant asOf) {
        return status == AuthSessionStatus.ACTIVE && expiresAt.isAfter(asOf);
    }

    public boolean isActiveAt(Instant asOf, java.time.Duration heartbeatGrace) {
        return isActiveAt(asOf) && !lastActivityAt.plus(heartbeatGrace).isBefore(asOf);
    }

    public void touchActivity(Instant now) {
        this.lastActivityAt = now;
    }

    public void revoke(Instant now, String reason) {
        if (status != AuthSessionStatus.ACTIVE) {
            return;
        }
        status = AuthSessionStatus.REVOKED;
        revokedAt = now;
        revokedReason = reason;
    }
}
