package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BiometricTemplateCryptoTest {
    private static final String KEY = Base64.getEncoder().encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.US_ASCII));

    @Test
    void encryptsWithDifferentStoredBytesAndDecrypts() {
        BiometricTemplateCrypto vault = vault(KEY, new MockEnvironment());
        byte[] plain = "fake-embedding-vector-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] stored = vault.encrypt(plain);
        assertThat(stored).isNotEqualTo(plain);
        assertThat(vault.decrypt(stored)).isEqualTo(plain);
    }

    @Test
    void tamperedOrWrongKeyCiphertextFailsAuthentication() {
        byte[] stored = vault(KEY, new MockEnvironment()).encrypt("fake-embedding-vector-bytes".getBytes(StandardCharsets.UTF_8));
        stored[stored.length - 1] ^= 1;
        assertThatThrownBy(() -> vault(KEY, new MockEnvironment()).decrypt(stored)).isInstanceOf(IllegalStateException.class);
        byte[] original = vault(KEY, new MockEnvironment()).encrypt("fake-embedding-vector-bytes".getBytes(StandardCharsets.UTF_8));
        String other = Base64.getEncoder().encodeToString("abcdefghijklmno01234567890123456".getBytes(StandardCharsets.US_ASCII));
        assertThatThrownBy(() -> vault(other, new MockEnvironment()).decrypt(original)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withNoKeyConfiguredOutsideProd_passesBytesThroughUnchanged() {
        BiometricTemplateCrypto vault = vault("", new MockEnvironment());
        byte[] plain = "fake-embedding-vector-bytes".getBytes(StandardCharsets.UTF_8);
        assertThat(vault.encrypt(plain)).isEqualTo(plain);
        assertThat(vault.decrypt(plain)).isEqualTo(plain);
    }

    @Test
    void withNoKeyConfiguredInProd_failsClosedAtStartup() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatThrownBy(() -> vault("", prod)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void decryptingALegacyUnencryptedTemplate_isAPassthrough() {
        BiometricTemplateCrypto vault = vault(KEY, new MockEnvironment());
        byte[] legacyPlaintext = "pre-V238-plaintext-embedding".getBytes(StandardCharsets.UTF_8);
        assertThat(vault.decrypt(legacyPlaintext)).isEqualTo(legacyPlaintext);
    }

    private BiometricTemplateCrypto vault(String key, MockEnvironment environment) {
        BiometricTemplateCrypto vault = new BiometricTemplateCrypto("isolated-test-key", key, environment);
        vault.validate();
        return vault;
    }
}
