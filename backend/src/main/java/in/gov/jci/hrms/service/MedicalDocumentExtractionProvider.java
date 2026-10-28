package in.gov.jci.hrms.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Seam for Medical Bill Workspace requirement 2 ("generate an initial draft from uploaded evidence
 * using an extraction-provider boundary"). No OCR/document-AI vendor was wired through MED-2;
 * MED-12B evaluates and wires a self-hosted engine through this same interface -
 * {@link UnavailableMedicalDocumentExtractionProvider} remains the fail-closed default whenever a
 * real provider isn't enabled or isn't healthy, mirroring {@code LivenessProvider}/
 * {@code UnavailableLivenessProvider}'s seam exactly (see docs/security/BIOMETRIC_DEVICE_GATE.md
 * for that precedent).
 *
 * <p>A real implementation means adding a
 * {@code @Component("realMedicalDocumentExtractionProviderImpl") @Profile("!test")} bean of this
 * interface, config-flag-gated off by default (same shape as {@code MinivisionLivenessProvider}).
 * This interface deliberately never invents field values - every {@link ExtractionResult} either
 * names exactly what was read, at what confidence, or is {@link ExtractionResult#unavailable};
 * nothing in this codebase may synthesize a plausible-looking value when extraction did not
 * actually run. {@code itemName}/{@code extractedProviderName}/etc. preserve original-language
 * text verbatim - no transliteration is performed anywhere in this pipeline.
 */
public interface MedicalDocumentExtractionProvider {

    /** {@code pageStart}/{@code pageEnd} let a real provider slice a combined multi-page packet to
     * just the identified pages for this document, rather than processing the whole file. */
    record ExtractionRequest(Long claimId, Long documentId, String documentType, byte[] fileBytes, String mimeType,
                              Integer pageStart, Integer pageEnd) {
    }

    /**
     * One extracted candidate expense line. Every field nullable - absent means "not confidently
     * read," never a fabricated zero/blank. {@code warningCodes} carries line-level reconciliation
     * findings (e.g. {@code POSSIBLE_DUPLICATE_ACROSS_DOCUMENTS}, {@code ARITHMETIC_DISCREPANCY})
     * the generation service attaches during assembly - a provider may also flag its own
     * uncertainty codes here (e.g. {@code HANDWRITING_UNREADABLE}).
     */
    record ExtractedLine(String itemName, BigDecimal quantity, String unit, BigDecimal unitAmount,
                          BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal netAmount,
                          Double confidence, List<String> warningCodes, boolean possibleDeposit) {
    }

    record ExtractionResult(boolean available, String providerCode, String reasonCode, String providerName,
                             LocalDate documentDate, String invoiceNumber, BigDecimal amount,
                             Double overallConfidence, String providerVersion, String patientNameOnDocument,
                             String treatmentInfo, List<String> documentWarningCodes, List<ExtractedLine> lines) {

        public static ExtractionResult unavailable(String reasonCode) {
            return new ExtractionResult(false, "UNAVAILABLE", reasonCode, null, null, null, null, null,
                    null, null, null, List.of(), List.of());
        }
    }

    ExtractionResult extract(ExtractionRequest request);

    /** Identifies which provider bean produced a generation run, for the fingerprint and audit trail. */
    default String providerCode() {
        return getClass().getSimpleName();
    }

    default String providerVersion() {
        return "unspecified";
    }
}
