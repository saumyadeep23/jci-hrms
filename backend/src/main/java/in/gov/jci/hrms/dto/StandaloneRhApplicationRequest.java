package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record StandaloneRhApplicationRequest(
        @NotNull Long rhHolidayId,
        @NotBlank String reason,
        Boolean outstationIntent,
        Instant outstationDepartureAt,
        Instant outstationReturnAt,
        String outstationAddress,
        String outstationContact
) { }
