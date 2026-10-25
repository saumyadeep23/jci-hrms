package in.gov.jci.hrms.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * VAPT remediation (RVAPT-H4): rejects any JWT issued before its subject's
 * {@code application_users.token_valid_after} - set by LoginAuthService.invalidateActiveSessions
 * on logout. This is what makes {@code POST /api/auth/logout} actually invalidate a captured
 * token server-side, instead of only clearing the browser's own cookie (the original gap -
 * stateless JWT validation alone has no revocation concept).
 *
 * <p>{@code token_valid_after} is read through a short-TTL cache rather than on every single
 * request: this app is a stateless resource server by design (SecurityConfig), so adding an
 * unconditional per-request DB round trip to every authenticated call would undo that. A 15-second
 * cache means a logout takes effect for that same user's other active requests within at most 15
 * seconds - an accepted, documented tradeoff, not a silent gap: see
 * VAPT_REMEDIATION_SUMMARY.md.
 */
@Component
public class TokenValidAfterValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error ERROR = new OAuth2Error("invalid_token",
            "This token was issued before the account's last logout/invalidation and is no longer valid.", null);

    private final ApplicationUserRepository userRepository;
    private final Cache<String, Optional<Instant>> tokenValidAfterCache;

    public TokenValidAfterValidator(ApplicationUserRepository userRepository) {
        this.userRepository = userRepository;
        this.tokenValidAfterCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(15))
                .maximumSize(10_000)
                .build();
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String username = token.getSubject();
        if (username == null || token.getIssuedAt() == null) {
            return OAuth2TokenValidatorResult.success();
        }
        Optional<Instant> tokenValidAfter = tokenValidAfterCache.get(username, this::lookup);
        if (tokenValidAfter.isPresent() && token.getIssuedAt().isBefore(tokenValidAfter.get())) {
            return OAuth2TokenValidatorResult.failure(ERROR);
        }
        return OAuth2TokenValidatorResult.success();
    }

    private Optional<Instant> lookup(String username) {
        return userRepository.findByUsername(username)
                .map(in.gov.jci.hrms.entity.ApplicationUser::getTokenValidAfter)
                .filter(java.util.Objects::nonNull);
    }
}
