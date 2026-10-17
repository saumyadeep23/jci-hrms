package in.gov.jci.hrms.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Read-only promotion-path preview.  Never creates a promotion transaction.
 * Reports whether an effective approved R&P rule exists for the given path,
 * and shows target group capacity as-of the requested date.
 */
public record RpPromotionPathPreviewResponse(
        boolean pathExists,
        String ruleSetCode,
        String ruleSetTitle,
        LocalDate ruleEffectiveFrom,
        LocalDate ruleEffectiveTo,
        String promotionMode,

        /** Whether the requested target grade scale is explicitly listed in the rule. */
        boolean targetScalePermitted,

        /** The target group's total sanctioned count. */
        int targetGroupSanctionedCount,

        /** Number of currently active seats in the target group as-of the business date. */
        long targetGroupSeatsActive,

        /** Number of currently vacant seats in the target group as-of the business date. */
        long targetGroupSeatsVacant,

        /**
         * Non-empty when pathExists is false or targetScalePermitted is false.
         * Each entry is a human-readable reason the path is invalid.
         */
        List<String> rejectionReasons
) {}
