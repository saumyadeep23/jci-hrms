package in.gov.jci.hrms.dto;

import java.util.List;

/** Result of one validated, idempotent legacy JCIECCS loan-register import. */
public record JciEccsLegacyLoanImportResponse(int importedLoans, int skippedExistingLoans,
                                               int importedRepayments, List<String> warnings) {
}
