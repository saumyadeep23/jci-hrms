package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** HR recommends verified amounts; this record is not a Finance sanction. */
public record TravelClaimHrAssessment(Integer snapshotVersion, List<Line> lines, Totals totals,
        String remarks, Long assessedBy, Instant assessedAt, String inputFingerprint) {
    public record Rate(Long policyRowId, String label, BigDecimal amount) {}
    public record Line(String key, String component, Long itemId, String date, String description,
            BigDecimal claimedAmount, BigDecimal ceilingAmount, BigDecimal defaultAmount,
            BigDecimal recommendedAmount, String remarks, BigDecimal daPercent, BigDecimal maxDaPercent,
            List<Rate> rateOptions, Long ratePolicyRowId, BigDecimal selectedRate) {}
    public record Totals(BigDecimal claimedTotal, BigDecimal recommendedTotal, BigDecimal advance,
            BigDecimal netRecommended) {}
    public record Decision(String key, BigDecimal amount, String remarks, BigDecimal daPercent, Long ratePolicyRowId) {}
    public record Request(Integer snapshotVersion, List<Decision> lines, String remarks) {}
}
