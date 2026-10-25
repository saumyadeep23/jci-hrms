package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/** Employee Claim Form's live "provisional admissibility" preview, computed the same way (and from the same statutory rates) as the real submission - never a client-side estimate. */
public record CeaProvisionalAdmissibilityResponse(
        BigDecimal admissibleAmount,
        BigDecimal monthlyRate,
        long totalMonths,
        String basis
) {
}
