package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The single most important test in the biometric/device anti-spoofing feature: with no real
 * vendor wired, LivenessProvider and AttestationProvider must NEVER approve - any input, any
 * shape, always denies. If either of these ever starts returning passed=true by default, the
 * biometric attendance gate would silently stop requiring real liveness/attestation evidence.
 */
class UnavailableProviderStubsTest {

    @Test
    void unavailableLivenessProvider_alwaysDenies_regardlessOfInput() {
        UnavailableLivenessProvider provider = new UnavailableLivenessProvider();

        assertDenied(provider.assess(new LivenessProvider.LivenessAssessmentRequest(1L, 1L, "BLINK", UUID.randomUUID(), List.of(new byte[0]), List.of(Instant.now()))));
        assertDenied(provider.assess(new LivenessProvider.LivenessAssessmentRequest(1L, 1L, "HEAD_TURN", UUID.randomUUID(), List.of("frames".getBytes()), List.of(Instant.now()))));
        assertDenied(provider.assess(new LivenessProvider.LivenessAssessmentRequest(null, null, null, null, null, null)));
    }

    @Test
    void unavailableAttestationProvider_alwaysDenies_regardlessOfInput() {
        UnavailableAttestationProvider provider = new UnavailableAttestationProvider();

        assertDenied(provider.verify(new AttestationProvider.AttestationRequest(1L, 1L, AttestationProvider.Platform.ANDROID_PLAY_INTEGRITY, "token", "nonce")));
        assertDenied(provider.verify(new AttestationProvider.AttestationRequest(1L, 1L, AttestationProvider.Platform.APPLE_APP_ATTEST, "forged-token", "nonce")));
        assertDenied(provider.verify(new AttestationProvider.AttestationRequest(null, null, null, null, null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"BLINK", "HEAD_TURN", "FOLLOW_DOT", "ANYTHING_ELSE"})
    void unavailableLivenessProvider_deniesForEveryChallengeType(String challengeType) {
        assertDenied(new UnavailableLivenessProvider().assess(new LivenessProvider.LivenessAssessmentRequest(1L, 1L, challengeType, UUID.randomUUID(), List.of(new byte[]{1, 2, 3}), List.of(Instant.now()))));
    }

    private void assertDenied(LivenessProvider.LivenessResult result) {
        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isNotBlank();
    }

    private void assertDenied(AttestationProvider.AttestationResult result) {
        assertThat(result.passed()).isFalse();
        assertThat(result.reasonCode()).isNotBlank();
    }
}
