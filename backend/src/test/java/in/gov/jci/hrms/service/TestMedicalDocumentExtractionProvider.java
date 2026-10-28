package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test-only controllable double for {@link MedicalDocumentExtractionProvider}, mirroring
 * {@link TestLivenessProvider}. Defaults to the same {@code unavailable} outcome the real
 * {@link UnavailableMedicalDocumentExtractionProvider} always returns in production (no vendor is
 * wired), so tests exercise the real fail-closed behaviour unless a test explicitly opts a
 * document into a simulated extraction via {@link #forceResult} or {@link #line}. This is also
 * how MED-12A's full extraction/generation contract (multi-line results, low confidence, patient
 * mismatch, arithmetic mismatch, flagged deposits) is proven in CI independent of whether a real
 * self-hosted OCR service (MED-12B) is running.
 *
 * <p>Also records every {@link MedicalDocumentExtractionProvider.ExtractionRequest} it receives,
 * so a test can assert that real uploaded bytes/mime type/page range actually reached the
 * provider (closing the "null placeholders" gap) rather than only asserting on the response.
 */
@Component
@Profile("test")
public class TestMedicalDocumentExtractionProvider implements MedicalDocumentExtractionProvider {

    private final Map<Long, ExtractionResult> resultByDocumentId = new ConcurrentHashMap<>();
    private final Map<Long, ExtractionRequest> lastRequestByDocumentId = new ConcurrentHashMap<>();
    private volatile long artificialDelayMs = 0;

    @Override
    public ExtractionResult extract(ExtractionRequest request) {
        lastRequestByDocumentId.put(request.documentId(), request);
        if (artificialDelayMs > 0) {
            try {
                Thread.sleep(artificialDelayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ExtractionResult forced = resultByDocumentId.get(request.documentId());
        return forced != null ? forced : ExtractionResult.unavailable("EXTRACTION_PROVIDER_UNAVAILABLE");
    }

    /** Test-only: widens the phase-2 window in {@code MedicalClaimDraftGenerationConcurrencyTest} so a
     * concurrent second generate() call deterministically observes the first run's PENDING status. */
    public void setArtificialDelayMs(long delayMs) {
        this.artificialDelayMs = delayMs;
    }

    public ExtractionRequest lastRequestFor(Long documentId) {
        return lastRequestByDocumentId.get(documentId);
    }

    /** Header-only simulated extraction (no itemized lines) - MED-2's original scope. */
    public void forceResult(Long documentId, String providerName, LocalDate documentDate, String invoiceNumber,
                             BigDecimal amount, double confidence) {
        resultByDocumentId.put(documentId, new ExtractionResult(true, "TEST_PROVIDER", null, providerName,
                documentDate, invoiceNumber, amount, confidence, "test-1", null, null, List.of(), List.of()));
    }

    /** Full control for MED-12A: header + itemized lines + patient name + document-level warnings. */
    public void forceResult(Long documentId, ExtractionResult result) {
        resultByDocumentId.put(documentId, result);
    }

    public void clear() {
        resultByDocumentId.clear();
        lastRequestByDocumentId.clear();
    }

    /** Small builder so tests can assemble a multi-line ExtractionResult readably. */
    public static final class ResultBuilder {
        private String providerName;
        private LocalDate documentDate;
        private String invoiceNumber;
        private BigDecimal amount;
        private Double overallConfidence;
        private String patientNameOnDocument;
        private String treatmentInfo;
        private final List<String> documentWarningCodes = new ArrayList<>();
        private final List<ExtractedLine> lines = new ArrayList<>();

        public static ResultBuilder header(String providerName, LocalDate documentDate, String invoiceNumber, BigDecimal amount) {
            ResultBuilder b = new ResultBuilder();
            b.providerName = providerName;
            b.documentDate = documentDate;
            b.invoiceNumber = invoiceNumber;
            b.amount = amount;
            b.overallConfidence = 0.95;
            return b;
        }

        public ResultBuilder confidence(double c) { this.overallConfidence = c; return this; }
        public ResultBuilder patient(String name) { this.patientNameOnDocument = name; return this; }
        public ResultBuilder treatmentInfo(String info) { this.treatmentInfo = info; return this; }
        public ResultBuilder documentWarning(String code) { this.documentWarningCodes.add(code); return this; }

        public ResultBuilder line(String itemName, BigDecimal quantity, String unit, BigDecimal unitAmount,
                                   BigDecimal discountAmount, BigDecimal taxAmount, BigDecimal netAmount,
                                   double confidence, boolean possibleDeposit, String... warningCodes) {
            lines.add(new ExtractedLine(itemName, quantity, unit, unitAmount, discountAmount, taxAmount, netAmount,
                    confidence, List.of(warningCodes), possibleDeposit));
            return this;
        }

        public ExtractionResult build() {
            return new ExtractionResult(true, "TEST_PROVIDER", null, providerName, documentDate, invoiceNumber,
                    amount, overallConfidence, "test-1", patientNameOnDocument, treatmentInfo,
                    List.copyOf(documentWarningCodes), List.copyOf(lines));
        }
    }
}
