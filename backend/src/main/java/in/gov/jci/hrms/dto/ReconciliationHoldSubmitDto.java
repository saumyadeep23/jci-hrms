package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Transitions a DRAFT reconciliation request to SUBMITTED, supplying all mandatory hold data. */
public record ReconciliationHoldSubmitDto(
        @NotBlank String discrepancySummary,
        @NotBlank String sourceDocRefs,
        @NotNull  LocalDate requestedEffectiveDate
) {}
