package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * Input command for sanctionAndConsume.
 * The caller must supply the idempotency key; all journey/authority fields are
 * optional at this stage (inputs for future LTC-4/5 integration).
 */
public record LtcSanctionCommand(
        Long entitlementId,
        String idempotencyKey,

        // Journey details (optional)
        String journeyFrom,
        String journeyTo,
        LocalDate journeyStartDate,
        LocalDate journeyEndDate,
        Integer travellerCount,

        // ALMS leave (optional; for future LTC-4)
        String almsLeaveType,
        Integer almsLeaveDays,

        // TA/DA (optional; for future LTC-8)
        String taEntitlementClass,
        Integer daEntitlementDays,

        // Authority (optional; for future LTC-5)
        Long recommendingAuthorityId,
        String recommendingAuthorityName,
        Long sanctioningAuthorityId,
        String sanctioningAuthorityName
) {}
