package in.gov.jci.hrms.service;

import java.time.Instant;
import java.util.List;

/**
 * Seam for gate check #6 ("live face / PAD / deepfake-risk verification passes") - presence
 * attack detection (PAD) and deepfake-risk assessment of the captured response to a server-issued
 * challenge (blink / head-turn / follow-dot, see {@link BiometricChallengeService}).
 * No vendor is wired in this codebase - {@link UnavailableLivenessProvider} is the only
 * implementation shipped, and it always DENIES (fail-closed). Supplying a real vendor means adding
 * a {@code @Component @Primary @Profile("!test")} bean of this interface, named so it supersedes
 * the stub (see {@link UnavailableLivenessProvider}'s {@code @ConditionalOnMissingBean}) - document
 * that seam in docs/security/BIOMETRIC_DEVICE_GATE.md rather than hand-rolling detection logic here.
 */
public interface LivenessProvider {

    /**
     * {@code captureData} is an opaque capture payload (frames/video) the client produced while
     * performing {@code challengeType}'s cue sequence; this interface deliberately does not decode
     * or interpret it - that is the vendor SDK's job. {@code frameTimestamps} supports
     * timing/frame-continuity validation (replay and injected-stream detection) independent of the
     * vendor's own risk scoring.
     */
    record LivenessAssessmentRequest(Long employeeId, Long registeredDeviceId, String challengeType, byte[] captureData, List<Instant> frameTimestamps) {
    }

    record LivenessResult(boolean passed, String reasonCode) {
        public static LivenessResult deny(String reasonCode) {
            return new LivenessResult(false, reasonCode);
        }
    }

    LivenessResult assess(LivenessAssessmentRequest request);
}
