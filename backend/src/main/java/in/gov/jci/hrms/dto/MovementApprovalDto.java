package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

public record MovementApprovalDto(
        @NotNull Long expectedVersion,
        String remarks
) {
}
