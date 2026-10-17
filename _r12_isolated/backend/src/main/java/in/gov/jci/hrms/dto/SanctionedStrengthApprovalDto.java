package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

public record SanctionedStrengthApprovalDto(
        @NotNull Long expectedVersion,
        String remarks
) {}
