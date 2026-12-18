package in.gov.jci.hrms.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class CookieBearerTokenResolverTest {

    private final CookieBearerTokenResolver resolver = new CookieBearerTokenResolver();

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/login", "/api/public/activation",
            "/api/public/feedback", "/api/public/password/reset", "/api/public/password/setup"})
    void preAuthenticationPost_ignoresStaleCookieAndHeader(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        request.setCookies(new Cookie(CookieBearerTokenResolver.COOKIE_NAME, "revoked-session"));
        request.addHeader("Authorization", "Bearer stale-token");

        assertThat(resolver.resolve(request)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/me", "/api/auth/logout", "/api/auth/login/extra", "/api/public/password-other/reset"})
    void protectedPost_stillResolvesSession(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        request.setCookies(new Cookie(CookieBearerTokenResolver.COOKIE_NAME, "session-token"));

        assertThat(resolver.resolve(request)).isEqualTo("session-token");
    }

    @Test
    void passwordLoginCookie_takesPrecedenceOverStaleLegacyAuthorizationHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer stale-developer-token");
        request.setCookies(new Cookie(CookieBearerTokenResolver.COOKIE_NAME, "fresh-password-login-token"));

        assertThat(resolver.resolve(request)).isEqualTo("fresh-password-login-token");
    }

    @Test
    void authorizationHeader_remainsSupportedWhenNoPasswordLoginCookieExists() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer developer-or-oidc-token");

        assertThat(resolver.resolve(request)).isEqualTo("developer-or-oidc-token");
    }

    @Test
    void missingCookieAndHeader_resolvesNoToken() {
        assertThat(resolver.resolve(new MockHttpServletRequest())).isNull();
    }
}
