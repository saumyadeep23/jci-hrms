package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Summary response for an employee's LTC entitlement ledger. */
public record LtcEntitlementSummary(
        Long employeeId,
        int availableCount,
        int reservedCount,
        int consumedCount,
        int expiredCount,
        int unavailableCount,
        List<EntitlementRow> entries
) {
    public record EntitlementRow(
            Long id,
            String regime,
            String entitlementType,
            Integer blockStartYear,
            Integer blockEndYear,
            Integer subBlockStartYear,
            Integer subBlockEndYear,
            Integer freshRecruitServiceYear,
            LocalDate originalValidityStart,
            LocalDate originalValidityEnd,
            boolean carryForward,
            LocalDate carryForwardValidityEnd,
            String ltc1CarryForwardRuleCode,
            Integer ltc1CarryForwardRuleVersion,
            String govtExtensionNotificationRef,
            LocalDate govtExtensionValidityEnd,
            LocalDate effectiveValidityEnd,
            String status,
            String lastStatusChangeReason,
            Instant generatedAt,
            Instant reservedAt,
            Instant consumedAt,
            Instant expiredAt,
            Instant unavailableAt,
            Instant restoredAt
    ) {}
}
