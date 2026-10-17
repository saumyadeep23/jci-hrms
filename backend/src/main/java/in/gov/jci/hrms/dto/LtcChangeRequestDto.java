package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcChangeRequestType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record LtcChangeRequestDto(
        @NotNull LtcChangeRequestType requestType,
        Long targetAuthorityId,
        Long targetRuleId,
        Long targetDispensationId,
        @NotBlank String proposedPayload,
        @NotBlank String justification
) {}
