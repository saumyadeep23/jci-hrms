package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MED-2's analog of UnavailableProviderStubsTest: with no real vendor wired, this provider must
 * NEVER report a successful extraction or fabricate a field value, regardless of input.
 */
class UnavailableMedicalDocumentExtractionProviderTest {

    @Test
    void alwaysReportsUnavailable_andNeverFabricatesAValue() {
        UnavailableMedicalDocumentExtractionProvider provider = new UnavailableMedicalDocumentExtractionProvider();

        MedicalDocumentExtractionProvider.ExtractionResult result = provider.extract(
                new MedicalDocumentExtractionProvider.ExtractionRequest(1L, 1L, "PHARMACY_INVOICE", "not-really-a-pdf".getBytes(), "application/pdf", 1, 1));

        assertThat(result.available()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("EXTRACTION_PROVIDER_UNAVAILABLE");
        assertThat(result.providerName()).isNull();
        assertThat(result.documentDate()).isNull();
        assertThat(result.invoiceNumber()).isNull();
        assertThat(result.amount()).isNull();
        assertThat(result.overallConfidence()).isNull();
        assertThat(result.patientNameOnDocument()).isNull();
        assertThat(result.lines()).isEmpty();
    }

    @Test
    void alwaysReportsUnavailable_evenForNullOrEmptyInput() {
        UnavailableMedicalDocumentExtractionProvider provider = new UnavailableMedicalDocumentExtractionProvider();

        MedicalDocumentExtractionProvider.ExtractionResult result = provider.extract(
                new MedicalDocumentExtractionProvider.ExtractionRequest(null, null, null, null, null, null, null));

        assertThat(result.available()).isFalse();
        assertThat(result.reasonCode()).isEqualTo("EXTRACTION_PROVIDER_UNAVAILABLE");
    }
}
