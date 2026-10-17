package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Transitions HOLD_APPROVED → CLEARANCE_SUBMITTED, supplying competent-authority clearance data. */
public record ReconciliationClearanceSubmitDto(
        @NotBlank String clearanceReference,
        @NotNull  LocalDate clearanceOrderDate,
        String approvedCorrectionDetails
) {}
