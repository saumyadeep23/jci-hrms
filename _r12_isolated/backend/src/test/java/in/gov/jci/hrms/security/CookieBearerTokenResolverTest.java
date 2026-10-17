package in.gov.jci.hrms.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class CookieBearerTokenResolverTest {

    private final CookieBearerTokenResolver resolver = new CookieBearerTokenResolver();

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
