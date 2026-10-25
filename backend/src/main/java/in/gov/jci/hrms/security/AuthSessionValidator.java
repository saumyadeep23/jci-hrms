package in.gov.jci.hrms.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Enforces "every authenticated request must validate that its session is still active" (single-
 * active-session policy, V248) by checking the JWT's own "jti" claim against auth_sessions.status
 * on every request - complementary to, not a replacement for, TokenValidAfterValidator's coarser
 * per-user token_valid_after cutoff.
 *
 * <p>A token with no "jti" claim is let through unchanged by this validator (fails open, not
 * closed): that covers a developer-pasted local-dev JWT (LoginPage's "Developer sign-in", which
 * never sets one) and any OIDC-issued token from a real external IdP (no IdP is provisioned for
 * any environment yet - CLAUDE.md) - this mechanism only applies to this app's own
 * LocalJwtMinter-issued, AuthSessionService-tracked sessions. A password-login JWT always carries
 * a jti from here on, so this is the live path for the policy this class exists for.
 *
 * <p>Same cache-based tradeoff as TokenValidAfterValidator, for the same reason (this is a
 * stateless resource server; an unconditional per-request DB round trip on every single
 * authenticated call would undo that): a revoked/expired session can still authenticate for up to
 * 15 seconds after revocation. last_activity_at is opportunistically bumped on a cache miss
 * (so at most once per 15 seconds per active session), which is also what keeps that column
 * reasonably fresh without its own dedicated per-request write.
 */
@Component
public class AuthSessionValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error ERROR = new OAuth2Error("invalid_token",
            "This session has been revoked or has expired.", null);

    private final AuthSessionRepository sessionRepository;
    private final Cache<String, Boolean> sessionActiveCache;
    private final Duration browserCloseGrace;

    public AuthSessionValidator(AuthSessionRepository sessionRepository) {
        this(sessionRepository, 2);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuthSessionValidator(AuthSessionRepository sessionRepository,
                                @org.springframework.beans.factory.annotation.Value("${hrms.auth.browser-close-grace-minutes:2}") long browserCloseGraceMinutes) {
        this.sessionRepository = sessionRepository;
        this.browserCloseGrace = Duration.ofMinutes(browserCloseGraceMinutes);
        this.sessionActiveCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(15))
                .maximumSize(10_000)
                .build();
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String sessionTokenId = token.getId();
        if (sessionTokenId == null) {
            return OAuth2TokenValidatorResult.success();
        }
        Boolean active = sessionActiveCache.get(sessionTokenId, this::lookupAndTouch);
        return Boolean.TRUE.equals(active) ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(ERROR);
    }

    private Boolean lookupAndTouch(String sessionTokenId) {
        Instant now = Instant.now();
        return sessionRepository.findBySessionTokenId(sessionTokenId)
                .map(session -> touchIfActive(session, now))
                .orElse(Boolean.FALSE);
    }

    private Boolean touchIfActive(AuthSession session, Instant now) {
        if (!session.isActiveAt(now, browserCloseGrace)) {
            return Boolean.FALSE;
        }
        session.touchActivity(now);
        sessionRepository.save(session);
        return Boolean.TRUE;
    }
}
