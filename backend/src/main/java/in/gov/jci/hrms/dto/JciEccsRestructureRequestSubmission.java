package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record JciEccsRestructureRequestSubmission(
        @NotNull Long loanId,
        @NotNull @Positive Integer requestedTenureMonths,
        @Size(max = 500) String reason
) {
}
