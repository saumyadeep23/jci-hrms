package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Finance sanction ledger; all monetary totals are derived server-side from line decisions. */
public record TravelClaimFinanceSanction(Integer snapshotVersion, List<Line> lines,
        BigDecimal claimedTotal, BigDecimal sanctionedTotal, BigDecimal advance,
        BigDecimal netBeforeDeduction, BigDecimal deductionAmount, String deductionReason,
        BigDecimal netPayable, BigDecimal roundingAdjustment, String remarks,
        Long checkedBy, Instant checkedAt, String declaration) {
    public record Line(String key, String component, String description, BigDecimal claimedAmount,
            BigDecimal hrRecommendedAmount, BigDecimal sanctionedAmount, String remarks, boolean actualFareSanctioned) {}
    public record Decision(String key, BigDecimal amount, String remarks, Boolean actualFareSanctioned) {}
    public record Request(Integer snapshotVersion, Instant hrAssessedAt, List<Decision> lines, Boolean checkedAndFoundCorrect,
            BigDecimal deductionAmount, String deductionReason, String remarks) {}
}
