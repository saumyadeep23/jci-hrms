package in.gov.jci.hrms.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Seam for Medical Bill Workspace requirement 2 ("generate an initial draft from uploaded evidence
 * using an extraction-provider boundary"). No OCR/document-AI vendor is wired in this codebase or
 * infra/ by default - {@link UnavailableMedicalDocumentExtractionProvider} is the fail-closed stub,
 * mirroring {@code LivenessProvider}/{@code UnavailableLivenessProvider}'s seam exactly (see
 * docs/security/BIOMETRIC_DEVICE_GATE.md for that precedent).
 *
 * <p>Supplying a real vendor means adding a
 * {@code @Component("realMedicalDocumentExtractionProviderImpl") @Profile("!test")} bean of this
 * interface, config-flag-gated off by default (same shape as {@code MinivisionLivenessProvider}) -
 * and, because this specific document set is medical evidence rather than a biometric signal,
 * doing so requires an explicit, approved data-handling decision first (see
 * docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md): this codebase must not send medical
 * documents to an external processor without that decision being made and recorded. This
 * interface deliberately never invents field values - every {@link ExtractionResult} either names
 * exactly what was read, at what confidence, or is {@link ExtractionResult#unavailable}; nothing in
 * this codebase may synthesize a plausible-looking value when extraction did not actually run.
 */
public interface MedicalDocumentExtractionProvider {

    record ExtractionRequest(Long claimId, Long documentId, String documentType, byte[] fileBytes, String mimeType) {
    }

    record ExtractionResult(boolean available, String providerCode, String reasonCode, String providerName,
                             LocalDate documentDate, String invoiceNumber, BigDecimal amount,
                             Double overallConfidence) {

        public static ExtractionResult unavailable(String reasonCode) {
            return new ExtractionResult(false, "UNAVAILABLE", reasonCode, null, null, null, null, null);
        }
    }

    ExtractionResult extract(ExtractionRequest request);
}
