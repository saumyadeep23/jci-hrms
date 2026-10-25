package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalRateCategory;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MedicalRateMasterRequest(
        @NotNull MedicalRateCategory category,
        @NotBlank String itemCode,
        @NotBlank String itemName,
        Long gradeScaleId,
        @NotBlank String unit,
        @NotNull @DecimalMin(value = "0", inclusive = true) BigDecimal rateAmount,
        Integer recurrenceMonths,
        String conditions,
        String providerConditions,
        @NotBlank String sourceDocument,
        String sourcePage,
        String amendmentReference,
        @NotNull LocalDate effectiveFrom,
        LocalDate effectiveTo) {
}
