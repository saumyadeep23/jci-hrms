package in.gov.jci.hrms.security.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {

    @Test
    void exactlyMinLength_isValid() {
        String password = "a".repeat(PasswordPolicy.MIN_LENGTH);
        assertThat(PasswordPolicy.validate(password, password)).isEqualTo(PasswordPolicy.Result.VALID);
    }

    @Test
    void oneUnderMinLength_isTooShort() {
        String password = "a".repeat(PasswordPolicy.MIN_LENGTH - 1);
        assertThat(PasswordPolicy.validate(password, password)).isEqualTo(PasswordPolicy.Result.TOO_SHORT);
    }

    @Test
    void exactlyMaxLength_isValid() {
        String password = "a".repeat(PasswordPolicy.MAX_LENGTH);
        assertThat(PasswordPolicy.validate(password, password)).isEqualTo(PasswordPolicy.Result.VALID);
    }

    @Test
    void oneOverMaxLength_isTooLong() {
        String password = "a".repeat(PasswordPolicy.MAX_LENGTH + 1);
        assertThat(PasswordPolicy.validate(password, password)).isEqualTo(PasswordPolicy.Result.TOO_LONG);
    }

    @Test
    void mismatchedConfirmation_isMismatch() {
        String password = "a".repeat(PasswordPolicy.MIN_LENGTH);
        assertThat(PasswordPolicy.validate(password, password + "x")).isEqualTo(PasswordPolicy.Result.MISMATCH);
    }

    @Test
    void blankPassword_isBlank() {
        assertThat(PasswordPolicy.validate("", "")).isEqualTo(PasswordPolicy.Result.BLANK);
        assertThat(PasswordPolicy.validate(null, null)).isEqualTo(PasswordPolicy.Result.BLANK);
    }

    @Test
    void longPassphraseWithSpaces_isValid_policyAllowsPassphrases() {
        String passphrase = "correct horse battery staple pattern";
        assertThat(PasswordPolicy.validate(passphrase, passphrase)).isEqualTo(PasswordPolicy.Result.VALID);
    }
}
