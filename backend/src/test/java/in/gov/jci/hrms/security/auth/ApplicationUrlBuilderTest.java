package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.config.HrmsPublicUrlProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationUrlBuilderTest {
    @Test
    void setupAndResetUseTheSameNormalizedOriginAndEncodeTokens() throws Exception {
        HrmsPublicUrlProperties properties = new HrmsPublicUrlProperties(new MockEnvironment());
        properties.setPublicUrl("https://example.test/");
        properties.afterPropertiesSet();
        ApplicationUrlBuilder urls = new ApplicationUrlBuilder(properties);

        assertThat(urls.passwordSetupUrl("dummy token&value"))
                .isEqualTo("https://example.test/setup-password?token=dummy%20token%26value");
        assertThat(urls.passwordResetUrl("dummy token&value"))
                .isEqualTo("https://example.test/reset-password?token=dummy%20token%26value");
        assertThat(urls.activationUrl("dummy token&value"))
                .isEqualTo("https://example.test/activate?token=dummy%20token%26value");
    }
}
