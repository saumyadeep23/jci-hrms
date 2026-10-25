package in.gov.jci.hrms.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Fail-closed stub - no document-extraction vendor is wired in this codebase. ALWAYS reports
 * unavailable; never fabricates a field value or a confidence score. Superseded by a real
 * {@code @Component("realMedicalDocumentExtractionProviderImpl")} implementation when one is
 * added and an explicit data-handling decision has been recorded (see this interface's own
 * Javadoc and docs/medical/MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md).
 */
@Component
@Profile("!test")
@ConditionalOnMissingBean(name = "realMedicalDocumentExtractionProviderImpl")
public class UnavailableMedicalDocumentExtractionProvider implements MedicalDocumentExtractionProvider {
    @Override
    public ExtractionResult extract(ExtractionRequest request) {
        return ExtractionResult.unavailable("EXTRACTION_PROVIDER_UNAVAILABLE");
    }
}
