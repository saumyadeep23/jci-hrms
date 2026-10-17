package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PostRejectRequestDto(
        @NotNull Long expectedVersion,
        @NotBlank String remarks
) {
}
