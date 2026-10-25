package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalRateCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MedicalClaimBillLineRequest(
        @NotNull MedicalRateCategory category,
        String itemCode,
        @NotBlank String itemName,
        String providerName,
        LocalDate serviceDate,
        @NotNull BigDecimal claimedAmount,
        BigDecimal quantity,
        String unit,
        String remarks
) {
}
