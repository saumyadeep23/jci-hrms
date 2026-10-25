package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record JciEccsTopUpRequestSubmission(
        @NotNull Long loanId,
        @NotNull @Positive BigDecimal topUpAmount,
        @NotNull @Positive Integer requestedTenureMonths,
        @Size(max = 500) String reason
) {
}
