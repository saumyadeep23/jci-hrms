package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.SanctionedScaleGroupAsOf;

import java.time.LocalDate;

/** Read-only approved sanctioned strength applicable on one business date. */
public record SanctionedStrengthAsOfResponse(Long groupId, String groupCode, LocalDate onDate,
                                             int sanctionedCount, LocalDate effectiveStartDate,
                                             LocalDate effectiveEndDate, Long sourceRequestId) {
    public static SanctionedStrengthAsOfResponse from(SanctionedScaleGroupAsOf value, LocalDate onDate) {
        return new SanctionedStrengthAsOfResponse(value.getGroup().getId(), value.getGroup().getGroupCode(), onDate,
                value.getSanctionedCount(), value.getEffectiveStartDate(), value.getEffectiveEndDate(),
                value.getSourceRequest().getId());
    }
}
