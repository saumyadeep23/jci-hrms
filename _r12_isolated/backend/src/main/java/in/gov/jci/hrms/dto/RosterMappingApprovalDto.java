package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

public record RosterMappingApprovalDto(
        @NotNull(message = "expectedVersion is required for optimistic concurrency")
        Long expectedVersion,

        String remarks
) {
}
