package in.gov.jci.hrms.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.stereotype.Component;

/**
 * Resolves the resource-server bearer token from the HttpOnly session cookie POST /api/auth/login
 * sets, then the standard Authorization header (which the OIDC path and the "Developer sign-in
 * (paste a JWT)" dev tool still use). A real password-login session must win over a stale legacy
 * browser-stored developer token; otherwise a stale header can make an otherwise valid cookie
 * session look unauthenticated. This is the
 * entire mechanism by which cookie-based password login reuses the existing stateless JWT
 * resource-server pipeline (see LocalJwtMinter's javadoc) instead of introducing a second,
 * parallel Authentication type that every existing @PreAuthorize/SecurityUtils call would need to
 * learn about.
 */
@Component
public class CookieBearerTokenResolver implements BearerTokenResolver {

    public static final String COOKIE_NAME = "hrms_access_token";

    private final DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();

    @Override
    public String resolve(HttpServletRequest request) {
        // These endpoints establish a session or authenticate using a recovery token.
        // permitAll alone does not stop the resource-server filter from validating an old JWT.
        // Ignore both cookie and header credentials so stale sessions cannot block recovery.
        String path = request.getServletPath();
        if ("POST".equals(request.getMethod()) && (
                "/api/auth/login".equals(path)
                || "/api/public/activation".equals(path)
                || "/api/public/feedback".equals(path)
                || path.startsWith("/api/public/password/"))) {
            return null;
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_NAME.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }
        return headerResolver.resolve(request);
    }
}
