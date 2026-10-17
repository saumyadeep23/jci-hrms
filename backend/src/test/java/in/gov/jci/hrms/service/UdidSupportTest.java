package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** UDID: exactly ^[A-Z]{2}\d{16}$ after upper-casing; masked and fingerprinted, never echoed. */
class UdidSupportTest {

    @Test
    void normalise_upperCasesLowerAndMixedCase_andTrims() {
        assertThat(UdidSupport.normalise("ab1234567890123456")).isEqualTo("AB1234567890123456");
        assertThat(UdidSupport.normalise("aB1234567890123456")).isEqualTo("AB1234567890123456");
        assertThat(UdidSupport.normalise("  ab1234567890123456  ")).isEqualTo("AB1234567890123456");
        assertThat(UdidSupport.normalise("   ")).isNull();
        assertThat(UdidSupport.normalise(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"AB1234567890123456", "ZZ0000000000000000", "MH9999999999999999"})
    void validValues(String udid) {
        assertThat(UdidSupport.isValid(udid)).isTrue();
        assertThat(udid).hasSize(UdidSupport.MAX_LENGTH);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "AB123456789012345",      // 17 chars (15 digits)
            "AB12345678901234567",    // 19 chars (17 digits)
            "A11234567890123456",     // one letter only
            "ABC234567890123456",     // three letters
            "1B1234567890123456",     // digit first
            "AB12345678901234X6",     // letter among the digits
            "AB 1234567890123456",    // space
            "AB-1234567890123456",    // hyphen
            "ab1234567890123456",     // lower case is only valid AFTER normalisation
            "AB１２３４５６７８９０１２３４５６" // full-width digits are not \d in the ASCII sense
    })
    void invalidValues(String udid) {
        assertThat(UdidSupport.isValid(udid)).isFalse();
    }

    @Test
    void normalisedLowerCaseInputBecomesValid() {
        assertThat(UdidSupport.isValid(UdidSupport.normalise("ab1234567890123456"))).isTrue();
    }

    @Test
    void mask_hidesTheMiddle_keepsPrefixAndLastFour() {
        assertThat(UdidSupport.mask("AB1234567890123456")).isEqualTo("AB••••••••••••3456");
        assertThat(UdidSupport.mask(null)).isNull();
        assertThat(UdidSupport.mask("AB1")).isEqualTo("••••");
    }

    @Test
    void fingerprint_isStable_shortAndDoesNotRevealTheValue() {
        String fp = UdidSupport.fingerprint("AB1234567890123456");

        assertThat(fp).isEqualTo(UdidSupport.fingerprint("AB1234567890123456")).hasSize(10).matches("[0-9a-f]{10}");
        assertThat(fp).isNotEqualTo(UdidSupport.fingerprint("AB1234567890123457"));
        assertThat("AB1234567890123456").doesNotContain(fp);
        assertThat(UdidSupport.fingerprint(null)).isNull();
    }
}
