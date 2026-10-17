package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Dedicated P3 deterministic checks for server-owned hash-chain canonicalization. */
class SecurityEventHasherTest {
    @Test void sameServerOwnedInputRecomputesToTheSameSha256Value() {
        String hash=SecurityEventHasher.hash("0".repeat(64),1,"SECURITY_ADMISSION","HIGH","TEST",Map.of("outcome","REJECTED"));
        assertThat(SecurityEventHasher.hash("0".repeat(64),1,"SECURITY_ADMISSION","HIGH","TEST",Map.of("outcome","REJECTED"))).isEqualTo(hash).hasSize(64);
    }
    @Test void nextEventUsesPriorHashAndChangingSequenceChangesHash() {
        String first=SecurityEventHasher.hash("0".repeat(64),1,"SECURITY_ADMISSION","INFO","ADMITTED",Map.of());
        String second=SecurityEventHasher.hash(first,2,"SECURITY_ADMISSION","INFO","ADMITTED",Map.of());
        assertThat(second).isNotEqualTo(first).isNotEqualTo(SecurityEventHasher.hash(first,1,"SECURITY_ADMISSION","INFO","ADMITTED",Map.of()));
    }
    @Test void contextOrderingDoesNotChangeCanonicalHash() {
        assertThat(SecurityEventHasher.hash("x",7,"EVENT","INFO","SAFE",Map.of("a",1,"b",2)))
            .isEqualTo(SecurityEventHasher.hash("x",7,"EVENT","INFO","SAFE",Map.of("b",2,"a",1)));
    }
}
