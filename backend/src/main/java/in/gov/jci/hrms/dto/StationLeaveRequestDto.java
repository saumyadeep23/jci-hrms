package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record StationLeaveRequestDto(
        @NotNull Instant departureAt,
        @NotNull Instant returnAt,
        @NotBlank String outstationAddress,
        @NotBlank String contactDetails,
        @NotBlank String purpose
) { }
