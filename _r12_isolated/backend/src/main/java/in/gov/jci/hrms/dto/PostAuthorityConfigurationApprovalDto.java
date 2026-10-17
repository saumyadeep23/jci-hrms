package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

/** Body for the checker's approve / reject / return actions on a POST-08 authority request. */
public record PostAuthorityConfigurationApprovalDto(
        @NotNull(message = "expectedVersion is required for optimistic concurrency")
        Long expectedVersion,

        String remarks
) {
}
