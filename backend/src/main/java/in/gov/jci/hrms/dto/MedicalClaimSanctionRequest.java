package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record MedicalClaimSanctionRequest(
        @NotNull BigDecimal grossSanctionedAmount,
        BigDecimal tdsAmount,
        BigDecimal advanceAdjustmentAmount,
        String remarks
) {
}
