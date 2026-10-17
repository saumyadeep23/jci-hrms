package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.TokenStatus;
import in.gov.jci.hrms.repository.PasswordCredentialTokenRepository;
import in.gov.jci.hrms.security.onboarding.InvitationTokenService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Generalizes InvitationTokenService's raw-token generation/hashing to a full lifecycle
 * (issue/validate/consume/revoke) shared by both {@link TokenPurpose#INITIAL_PASSWORD_SETUP} and
 * {@link TokenPurpose#PASSWORD_RESET} - see {@link in.gov.jci.hrms.entity.PasswordCredentialToken}.
 * Every raw token this class returns exists in memory only for the caller's immediate use
 * (building the setup/reset email); nothing here ever logs one.
 */
@Service
@Transactional(readOnly = true)
public class PasswordCredentialTokenService {

    private final PasswordCredentialTokenRepository tokenRepository;
    private final InvitationTokenService rawTokenGenerator;

    public PasswordCredentialTokenService(PasswordCredentialTokenRepository tokenRepository, InvitationTokenService rawTokenGenerator) {
        this.tokenRepository = tokenRepository;
        this.rawTokenGenerator = rawTokenGenerator;
    }

    public record IssuedToken(PasswordCredentialToken entity, String rawToken) {
    }

    /** Any still-PENDING token of the same (user, purpose) is superseded first - this is what makes "resend invalidates the previous unused token" true for every caller, without a separate resend method. */
    @Transactional
    public IssuedToken issue(ApplicationUser user, TokenPurpose purpose, Long initiatedByUserId, Duration validity) {
        supersedePending(user.getId(), purpose, initiatedByUserId);

        String rawToken = rawTokenGenerator.generateRawToken();
        String hash = rawTokenGenerator.hash(rawToken);
        Instant expiresAt = Instant.now().plus(validity);
        PasswordCredentialToken token = tokenRepository.save(
                new PasswordCredentialToken(user, purpose, initiatedByUserId, hash, expiresAt));
        return new IssuedToken(token, rawToken);
    }

    private void supersedePending(Long userId, TokenPurpose purpose, Long revokedByUserId) {
        List<PasswordCredentialToken> pending = tokenRepository.findByUser_IdAndPurposeAndStatus(userId, purpose, TokenStatus.PENDING);
        Instant now = Instant.now();
        for (PasswordCredentialToken token : pending) {
            token.revoke(revokedByUserId, now);
        }
    }

    public enum ValidationOutcome {
        VALID, INVALID, EXPIRED, USED
    }

    public record Validation(ValidationOutcome outcome, PasswordCredentialToken token) {
    }

    /** Read-only status check for the frontend's expired/invalid/already-used states - does not consume the token. */
    public Validation validate(String rawToken) {
        String hash = rawTokenGenerator.hash(rawToken);
        Optional<PasswordCredentialToken> found = tokenRepository.findByTokenHash(hash);
        if (found.isEmpty()) {
            return new Validation(ValidationOutcome.INVALID, null);
        }
        PasswordCredentialToken token = found.get();
        return switch (token.getStatus()) {
            case USED -> new Validation(ValidationOutcome.USED, token);
            case REVOKED -> new Validation(ValidationOutcome.INVALID, token);
            case EXPIRED -> new Validation(ValidationOutcome.EXPIRED, token);
            case PENDING -> token.isExpired(Instant.now())
                    ? new Validation(ValidationOutcome.EXPIRED, token)
                    : new Validation(ValidationOutcome.VALID, token);
        };
    }

    /** Marks a VALID token USED and returns it. Throws IllegalStateException (caller's responsibility to have called validate() first, inside the same transaction, to decide how to respond) if it is not currently VALID. */
    @Transactional
    public PasswordCredentialToken consume(String rawToken) {
        Validation validation = validate(rawToken);
        if (validation.outcome() == ValidationOutcome.EXPIRED && validation.token() != null
                && validation.token().getStatus() == TokenStatus.PENDING) {
            validation.token().setStatus(TokenStatus.EXPIRED);
        }
        if (validation.outcome() != ValidationOutcome.VALID) {
            throw new IllegalStateException("Token is not consumable: " + validation.outcome());
        }
        PasswordCredentialToken token = validation.token();
        token.markUsed(Instant.now());
        return token;
    }
}
