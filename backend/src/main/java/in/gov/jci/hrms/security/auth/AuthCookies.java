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
 * backend's own listener instead.
 *
 * <p>VAPT remediation (RVAPT-M10/SEC-018, CSRF posture): SameSite=Strict, not Lax. The frontend
 * only ever calls this API same-origin (dev: Vite proxy; prod: same reverse-proxy origin - see
 * apiClient.ts), so there is no legitimate cross-site navigation that needs Lax's extra allowance
 * (carrying the cookie on a cross-site top-level GET) - tightening to Strict removes that
 * allowance entirely with no effect on any real flow, closing the CSRF gap Lax left open without
 * the frontend/backend coordination a double-submit CSRF token would require. See
 * VAPT_REMEDIATION_SUMMARY.md for the full decision record, including why a CSRF token was
 * deliberately not added on top of this.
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
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build();
    }

    public ResponseCookie clear() {
        return ResponseCookie.from(CookieBearerTokenResolver.COOKIE_NAME, "")
                .httpOnly(true)
                .secure(EnvironmentProfiles.isProductionLike(environment))
                .sameSite("Strict")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
    }
}
