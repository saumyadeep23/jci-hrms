package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test-only controllable double for {@link MedicalDocumentExtractionProvider}, mirroring
 * {@link TestLivenessProvider}. Defaults to the same {@code unavailable} outcome the real
 * {@link UnavailableMedicalDocumentExtractionProvider} always returns in production (no vendor is
 * wired), so tests exercise the real fail-closed behaviour unless a test explicitly opts a
 * document into a simulated successful extraction via {@link #forceResult}.
 */
@Component
@Profile("test")
public class TestMedicalDocumentExtractionProvider implements MedicalDocumentExtractionProvider {

    private final Map<Long, ExtractionResult> resultByDocumentId = new ConcurrentHashMap<>();

    @Override
    public ExtractionResult extract(ExtractionRequest request) {
        ExtractionResult forced = resultByDocumentId.get(request.documentId());
        return forced != null ? forced : ExtractionResult.unavailable("EXTRACTION_PROVIDER_UNAVAILABLE");
    }

    public void forceResult(Long documentId, String providerName, LocalDate documentDate, String invoiceNumber,
                             BigDecimal amount, double confidence) {
        resultByDocumentId.put(documentId,
                new ExtractionResult(true, "TEST_PROVIDER", null, providerName, documentDate, invoiceNumber, amount, confidence));
    }

    public void clear() {
        resultByDocumentId.clear();
    }
}
