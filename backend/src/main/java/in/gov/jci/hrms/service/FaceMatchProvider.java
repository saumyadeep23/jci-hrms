package in.gov.jci.hrms.service;

import java.math.BigDecimal;

/**
 * Seam for gate check #7 ("facial match passes"). The default implementation
 * ({@link EmbeddingCosineFaceMatchProvider}) is a REAL comparator, not a stub - it delegates to
 * FaceTemplateService's own cosine-similarity comparison, which is already in-house, deterministic
 * math (see that class's javadoc for why the embedding MODEL itself is explicitly out of scope
 * here). There is nothing to supersede with a vendor implementation unless a different comparison
 * algorithm is ever wanted; liveness/PAD/deepfake-risk and platform attestation are the two seams
 * that genuinely have no real implementation yet - see {@link LivenessProvider}/{@link AttestationProvider}.
 */
public interface FaceMatchProvider {

    FaceTemplateService.Verification match(Long employeeId, String probeBase64, BigDecimal threshold);
}
