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
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * Generalizes {@link UserInvitation}'s token pattern (SecureRandom + SHA-256, hash-only
 * persistence - tokenHash is the ONLY token representation ever stored, the raw token is
 * generated, emailed once by the caller, and never passed to this entity) to cover both initial
 * password setup and forgot-password reset via {@link TokenPurpose}, instead of duplicating this
 * whole table per purpose. Password setup/reset are deliberately kept separate from account
 * provisioning (UserInvitation/UserAccountStatus) - completing or failing a token here never
 * changes the associated user's account status or RBAC assignments.
 */
@Entity
@Table(name = "password_credential_tokens")
public class PasswordCredentialToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private ApplicationUser user;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 30, columnDefinition = "VARCHAR")
    private TokenPurpose purpose;

    /** Null for a self-service forgot-password request; the admin/system user id for an admin-issued initial setup. */
    @Column(name = "initiated_by_user_id")
    private Long initiatedByUserId;

    @Column(name = "token_hash", nullable = false, length = 128)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "VARCHAR")
    private TokenStatus status = TokenStatus.PENDING;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt = Instant.now();

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "revoked_by_user_id")
    private Long revokedByUserId;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Same optimistic-lock guard as UserInvitation.versionNo - concurrent consume-vs-consume/resend races fail one side with ObjectOptimisticLockingFailureException (mapped to 409 by GlobalExceptionHandler). */
    @Version
    @Column(name = "version_no")
    private Long versionNo;

    protected PasswordCredentialToken() {
    }

    public PasswordCredentialToken(ApplicationUser user, TokenPurpose purpose, Long initiatedByUserId, String tokenHash, Instant expiresAt) {
        this.user = user;
        this.purpose = purpose;
        this.initiatedByUserId = initiatedByUserId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    public Long getId() {
        return id;
    }

    public ApplicationUser getUser() {
        return user;
    }

    public TokenPurpose getPurpose() {
        return purpose;
    }

    public Long getInitiatedByUserId() {
        return initiatedByUserId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public TokenStatus getStatus() {
        return status;
    }

    public void setStatus(TokenStatus status) {
        this.status = status;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public Long getRevokedByUserId() {
        return revokedByUserId;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void markUsed(Instant now) {
        this.status = TokenStatus.USED;
        this.usedAt = now;
    }

    public void revoke(Long revokedByUserId, Instant now) {
        this.status = TokenStatus.REVOKED;
        this.revokedByUserId = revokedByUserId;
        this.revokedAt = now;
    }

    public boolean isExpired(Instant now) {
        return now.isAfter(expiresAt);
    }
}
