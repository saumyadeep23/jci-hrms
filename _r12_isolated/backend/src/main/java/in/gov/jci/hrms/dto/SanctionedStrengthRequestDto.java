package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * Request body for submit (CREATE_GROUP or AMEND_GROUP).
 * ACTIVATE_GROUP and DEACTIVATE_GROUP do not require a body beyond the path param.
 */
public record SanctionedStrengthRequestDto(
        @NotNull SanctionedGroupRequestType requestType,

        /** Required for CREATE_GROUP; ignored for AMEND_GROUP (code is immutable). */
        @Size(max = 30) String proposedGroupCode,

        @Size(max = 200) String proposedTitle,

        Cadre proposedCadre,

        Long proposedDepartmentId,
        Long proposedRoId,
        Long proposedDpcId,

        @Min(0) Integer proposedSanctionedNumber,

        LocalDate proposedEffectiveFrom,

        @Size(max = 200) String proposedSourceReference,

        String proposedRemarks,

        /** For CREATE_GROUP and AMEND_GROUP: grade scale IDs to include in the group. */
        List<Long> proposedGradeScaleIds,

        /** For CREATE_GROUP and AMEND_GROUP: each entry is (designationId, gradeScaleId). */
        List<AllowedCombinationDto> proposedCombinations,

        /** For AMEND_GROUP, ACTIVATE_GROUP, DEACTIVATE_GROUP: the target group ID. */
        Long targetGroupId
) {
    public record AllowedCombinationDto(
            @NotNull Long designationId,
            @NotNull Long gradeScaleId
    ) {}
}
