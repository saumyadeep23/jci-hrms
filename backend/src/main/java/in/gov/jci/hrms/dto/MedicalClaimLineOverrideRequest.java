package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record MedicalClaimLineOverrideRequest(@NotNull BigDecimal hrAllowedAmount, @NotBlank String reason) {
}
