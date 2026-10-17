package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.security.CookieBearerTokenResolver;
import in.gov.jci.hrms.security.EnvironmentProfiles;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Builds the Set-Cookie the login/logout endpoints emit. HttpOnly always (frontend JS never reads
 * the token - see AuthController); Secure is tied to whether the active Spring profile is
 * production-like (AuthenticationModeGuard's own "is this a real deployment" signal, reused here
 * rather than invented fresh), NOT to server.ssl.enabled - this app's own ALB does not yet
 * terminate TLS in any environment (CLAUDE.md: HTTP-only until an ACM cert is provisioned), so a
 * browser would silently refuse to ever send a Secure cookie back if this were tied to the
 * backend's own listener instead. SameSite=Lax is sufficient because the frontend only ever calls
 * this API same-origin (dev: Vite proxy: prod: same reverse-proxy origin - see apiClient.ts).
 */
@Component
public class AuthCookies {

    private final Environment environment;

    public AuthCookies(Environment environment) {
        this.environment = environment;
    }

    public ResponseCookie build(String jwt, Duration maxAge) {
        return ResponseCookie.from(CookieBearerTokenResolver.COOKIE_NAME, jwt)
                .httpOnly(true)
                .secure(EnvironmentProfiles.isProductionLike(environment))
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
    }

    public ResponseCookie clear() {
        return ResponseCookie.from(CookieBearerTokenResolver.COOKIE_NAME, "")
                .httpOnly(true)
                .secure(EnvironmentProfiles.isProductionLike(environment))
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
    }
}
