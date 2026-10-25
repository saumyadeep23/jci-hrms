package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Employee-submitted request for a brand-new JCIECCS loan - employeeId is always server-resolved from
 * the authenticated session, never taken from this body (see JciEccsLoanRequestController). */
public record JciEccsNewLoanRequestSubmission(
        @NotNull JciEccsLoanProductCode productCode,
        @NotNull @Positive java.math.BigDecimal requestedAmount,
        @Positive Integer requestedTenureMonths,
        @Size(max = 500) String reason
) {
}
