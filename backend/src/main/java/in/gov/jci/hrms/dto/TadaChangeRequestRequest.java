package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TadaChangeAction;
import in.gov.jci.hrms.entity.TadaChangeTargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.Map;

public record TadaChangeRequestRequest(
        @NotNull TadaChangeTargetType targetType,
        @NotNull TadaChangeAction action,
        Long targetEntitlementId,
        @NotNull Map<String, Object> proposedFields,
        @NotNull LocalDate effectiveFrom,
        @NotBlank String justification
) {
}
