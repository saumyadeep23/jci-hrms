package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * A manual correction against a staged BAS row: supplies a missing IN/OUT punch or explicitly
 * overrides a BAS-supplied IN/OUT punch. Never defaults a time - correctedValue is mandatory,
 * and reason is mandatory so the correction is always audited. Stored separately from the staged
 * row itself (bas_row_corrections) rather than overwriting the row's own proposed_in_time/
 * proposed_out_time, which stay exactly as the workbook supplied them.
 */
public record BasRowCorrectionRequest(
        @NotBlank String correctionType, // ADD_MISSING_IN/OUT or OVERRIDE_IN/OUT
        @NotNull LocalDateTime correctedValue,
        @NotBlank String reason
) { }
