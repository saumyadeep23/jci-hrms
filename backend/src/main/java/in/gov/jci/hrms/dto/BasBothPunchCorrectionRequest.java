package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/** One reviewed BAS row with neither punch supplied: both times are captured together, with one audited reason. */
public record BasBothPunchCorrectionRequest(
        @NotNull LocalDateTime correctedInTime,
        @NotNull LocalDateTime correctedOutTime,
        @NotBlank String reason
) { }
