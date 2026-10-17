package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentVaultCryptoTest {
    private static final String KEY = Base64.getEncoder().encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.US_ASCII));

    @Test
    void encryptsWithDifferentStoredBytesAndDecrypts() {
        DocumentVaultCrypto vault = vault(KEY);
        byte[] plain = "isolated test evidence".getBytes(StandardCharsets.UTF_8);
        byte[] stored = vault.encrypt(plain);
        assertThat(stored).isNotEqualTo(plain);
        assertThat(vault.decrypt(stored)).isEqualTo(plain);
    }

    @Test
    void tamperedOrWrongKeyCiphertextFailsAuthentication() {
        byte[] stored = vault(KEY).encrypt("isolated test evidence".getBytes(StandardCharsets.UTF_8));
        stored[stored.length - 1] ^= 1;
        assertThatThrownBy(() -> vault(KEY).decrypt(stored)).isInstanceOf(IllegalStateException.class);
        byte[] original = vault(KEY).encrypt("isolated test evidence".getBytes(StandardCharsets.UTF_8));
        String other = Base64.getEncoder().encodeToString("abcdefghijklmno01234567890123456".getBytes(StandardCharsets.US_ASCII));
        assertThatThrownBy(() -> vault(other).decrypt(original)).isInstanceOf(IllegalStateException.class);
    }

    private DocumentVaultCrypto vault(String key) {
        DocumentVaultCrypto vault = new DocumentVaultCrypto("isolated-test-key", key, new MockEnvironment());
        vault.validate();
        return vault;
    }
}
