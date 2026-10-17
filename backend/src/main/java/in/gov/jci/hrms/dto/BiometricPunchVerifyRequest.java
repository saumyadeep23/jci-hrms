package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.service.AttestationProvider;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * POST /api/v1/attendance/biometric-punch/verify - the second of the two mobile-app-only calls,
 * bundling evidence for gate checks #5-8 together with the punch itself (gate checks #1-4 are
 * resolved server-side from the authenticated employee + {@code deviceIdentifier}). Mobile-app
 * only - there is deliberately no browser/webcam equivalent of this endpoint.
 */
public record BiometricPunchVerifyRequest(
        @NotNull UUID sessionRef,
        @NotNull PunchType punchType,
        @NotBlank @Size(max = 150) String deviceIdentifier,
        UUID clientUuid,
        @NotNull Instant punchTime,
        @NotNull BigDecimal latitude,
        @NotNull BigDecimal longitude,
        BigDecimal accuracyMeters,
        Integer utcOffsetMinutes,
        Long deviceSequence,

        // gate check #5: challenge response
        @NotBlank @Size(max = 2000) String challengeSignatureBase64,

        // gate check #6: liveness/PAD/deepfake-risk - challengeType mirrors what /challenge issued
        String challengeType,
        @Size(max = 8_000_000) String livenessCaptureBase64,
        List<Instant> frameTimestamps,

        // gate check #7: facial match - an embedding, never an image (see FaceTemplateService)
        @NotBlank @Size(max = 12000) String faceProbeBase64,

        // gate check #8: platform attestation
        AttestationProvider.Platform attestationPlatform,
        @Size(max = 4000) String attestationToken
) {
}
