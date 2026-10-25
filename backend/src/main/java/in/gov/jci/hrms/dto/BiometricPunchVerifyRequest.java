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
 *
 * Frame-burst and raw-probe-image size/media-type caps are enforced again, defensively, inside
 * whichever provider actually decodes them (see {@code BiometricCaptureLimits}) - the annotations
 * below only bound the REQUEST shape (frame count, each frame's base64 length) before it reaches
 * that code.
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

        // gate check #6: liveness/PAD/deepfake-risk - challengeType mirrors what /challenge issued.
        // A bounded burst of still frames (JPEG/PNG), not a video blob - see LivenessProvider's javadoc.
        String challengeType,
        @Size(max = 8) List<@NotBlank @Size(max = 2_200_000) String> livenessFramesBase64,
        List<Instant> frameTimestamps,

        // gate check #7: facial match. faceProbeBase64 is an EMBEDDING, never an image (see
        // FaceTemplateService) - used by the default EmbeddingCosineFaceMatchProvider.
        // faceProbeImageBase64 is a raw probe IMAGE, used only when CompreFace mode is enabled
        // (FaceMatchProvider.requiredProbeKind() == RAW_IMAGE); null/ignored otherwise. Exactly one
        // of the two is read per request, decided server-side by which provider is active - the
        // client may send whichever one(s) it has, or both.
        @Size(max = 12000) String faceProbeBase64,
        @Size(max = 2_200_000) String faceProbeImageBase64,

        // gate check #8: platform attestation
        AttestationProvider.Platform attestationPlatform,
        @Size(max = 4000) String attestationToken
) {
}
