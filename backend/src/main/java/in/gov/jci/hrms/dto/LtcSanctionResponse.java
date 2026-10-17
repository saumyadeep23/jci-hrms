package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/** Response after a successful sanctionAndConsume. */
public record LtcSanctionResponse(
        Long id,
        String sanctionReference,
        Long entitlementId,
        Long employeeId,
        String regime,
        String entitlementType,
        Integer blockStartYear,
        Integer blockEndYear,
        Integer subBlockStartYear,
        Integer subBlockEndYear,
        Integer freshRecruitServiceYear,
        boolean carryForward,
        String ltc1RuleCode,
        Integer ltc1RuleVersion,
        String homeTown,
        String homeTownSource,
        String journeyFrom,
        String journeyTo,
        LocalDate journeyStartDate,
        LocalDate journeyEndDate,
        Integer travellerCount,
        String almsLeaveType,
        Integer almsLeaveDays,
        String taEntitlementClass,
        Integer daEntitlementDays,
        Long recommendingAuthorityId,
        String recommendingAuthorityName,
        Long sanctioningAuthorityId,
        String sanctioningAuthorityName,
        Instant sanctionedAt,
        String idempotencyKey
) {}
