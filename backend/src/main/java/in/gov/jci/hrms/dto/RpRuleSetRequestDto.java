package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.RpPromotionMode;
import in.gov.jci.hrms.entity.RpRuleSetRequestType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** Request body for the maker submission endpoint. */
public record RpRuleSetRequestDto(
        @NotNull RpRuleSetRequestType requestType,

        /** Required for AMEND_RULE, ACTIVATE_RULE, DEACTIVATE_RULE; null for CREATE_RULE. */
        Long targetRuleSetId,

        @Size(max = 30) String proposedRuleSetCode,
        @Size(max = 200) String proposedTitle,
        Cadre proposedCadre,
        Long proposedDepartmentId,
        Long proposedRoId,
        Long proposedDpcId,
        Long proposedFeederGroupId,
        Long proposedTargetGroupId,
        RpPromotionMode proposedPromotionMode,
        LocalDate proposedEffectiveFrom,
        LocalDate proposedEffectiveTo,
        @Size(max = 200) String proposedSourceReference,
        String proposedRemarks,

        List<Long> proposedFeederScaleIds,
        List<Long> proposedTargetScaleIds
) {}
