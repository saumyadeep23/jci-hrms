package in.gov.jci.hrms.service;

import java.math.BigDecimal;

/**
 * Seam for gate check #7 ("facial match passes"). The default implementation
 * ({@link EmbeddingCosineFaceMatchProvider}) is a REAL comparator, not a stub - it delegates to
 * FaceTemplateService's own cosine-similarity comparison, which is already in-house, deterministic
 * math, and operates on an EMBEDDING probe (never an image - see {@link ProbeKind#EMBEDDING}).
 * {@code CompreFaceFaceMatchProvider} is an alternative, configuration-driven implementation
 * (off unless {@code hrms.biometric.compreface.enabled=true}) that instead compares a raw probe
 * IMAGE against a CompreFace-managed face gallery; {@link #requiredProbeKind()} tells
 * {@link BiometricAttendanceGateService} which probe field of the verify request to hand the active
 * provider, so enabling CompreFace never silently reinterprets the embedding-only field as image
 * bytes. liveness/PAD/deepfake-risk and platform attestation remain the two seams with no vendor
 * wired at all by default - see {@link LivenessProvider}/{@link AttestationProvider}.
 */
public interface FaceMatchProvider {

    enum ProbeKind { EMBEDDING, RAW_IMAGE }

    /** Which verify-request probe field this provider expects. Default EMBEDDING - only an image-based vendor (CompreFace) overrides this. */
    default ProbeKind requiredProbeKind() {
        return ProbeKind.EMBEDDING;
    }

    FaceTemplateService.Verification match(Long employeeId, String probeBase64, BigDecimal threshold);
}
