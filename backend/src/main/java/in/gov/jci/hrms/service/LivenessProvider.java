package in.gov.jci.hrms.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Seam for gate check #6 ("live face / PAD / deepfake-risk verification passes") - presence
 * attack detection (PAD) and deepfake-risk assessment of the captured response to a server-issued
 * challenge (blink / head-turn / follow-dot, see {@link BiometricChallengeService}).
 * No vendor is wired in this codebase by default - {@link UnavailableLivenessProvider} is the
 * fail-closed stub; {@code MinivisionLivenessProvider} is the configuration-driven real
 * implementation (off unless {@code hrms.biometric.minivision.enabled=true}), both fail closed on
 * any ambiguity. Supplying a different vendor means adding a
 * {@code @Component("realLivenessProviderImpl") @Profile("!test")} bean of this interface -
 * document that seam in docs/security/BIOMETRIC_DEVICE_GATE.md rather than hand-rolling detection
 * logic here.
 */
public interface LivenessProvider {

    /**
     * {@code frames} is a bounded burst of opaque still-image captures (JPEG/PNG magic bytes,
     * {@link BiometricCaptureLimits#MIN_LIVENESS_FRAMES}-{@link BiometricCaptureLimits#MAX_LIVENESS_FRAMES}
     * frames, each at most {@link BiometricCaptureLimits#MAX_FRAME_BYTES} decoded bytes) the client
     * produced while performing {@code challengeType}'s cue sequence - this interface deliberately
     * does not interpret frame CONTENT, that is the vendor SDK's job. {@code frameTimestamps} (same
     * length as {@code frames}) supports timing/frame-continuity validation (replay and
     * injected-stream detection) independent of the vendor's own risk scoring. {@code sessionRef} is
     * the same session/challenge identifier the device's signature was verified against at gate
     * check #5 - passed through so a real vendor can correlate/bind its own risk assessment to this
     * specific challenge rather than treating the burst as a bare, session-less image set.
     */
    record LivenessAssessmentRequest(Long employeeId, Long registeredDeviceId, String challengeType, UUID sessionRef, List<byte[]> frames,
                                      List<Instant> frameTimestamps) {
    }

    record LivenessResult(boolean passed, String reasonCode) {
        public static LivenessResult deny(String reasonCode) {
            return new LivenessResult(false, reasonCode);
        }
    }

    LivenessResult assess(LivenessAssessmentRequest request);
}
