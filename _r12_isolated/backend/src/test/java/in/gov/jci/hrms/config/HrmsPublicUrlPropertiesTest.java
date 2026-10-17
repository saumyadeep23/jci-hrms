package in.gov.jci.hrms.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HrmsPublicUrlPropertiesTest {
    @Test void acceptsLocalHttpAndNormalizesSlash() {
        assertThat(HrmsPublicUrlProperties.validate("http://localhost:5173/", true, false).toString())
                .isEqualTo("http://localhost:5173");
    }

    @Test void rejectsMalformedOrigins() {
        for (String value : new String[] { "hrms.example", "https:///", "https://hrms.example?x=1", "https://hrms.example/#fragment", "https://user@hrms.example", "ftp://hrms.example" }) {
            assertThatThrownBy(() -> HrmsPublicUrlProperties.validate(value, false, false)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test void requiresConfiguredValueOutsideLocalDevelopment() {
        assertThatThrownBy(() -> HrmsPublicUrlProperties.validate(null, false, false)).isInstanceOf(IllegalStateException.class);
    }

    @Test void requiresHttpsInProduction() {
        assertThatThrownBy(() -> HrmsPublicUrlProperties.validate("http://hrms.example", false, true)).isInstanceOf(IllegalStateException.class);
        assertThat(HrmsPublicUrlProperties.validate("https://hrms.example", false, true).toString()).isEqualTo("https://hrms.example");
    }
}
