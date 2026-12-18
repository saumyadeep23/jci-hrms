package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * TA5: Finance approval of an examined claim. {@code approvedNetClaim} must be explicitly
 * confirmed by Finance - never silently defaulted from the TA2 calculation snapshot, even though
 * the workspace UI pre-fills it as a suggestion. {@code deductionAmount}/{@code deductionReason}
 * are optional, but a reason is mandatory whenever a deduction is present (enforced in the
 * service): {@code approvedNetClaim - deductionAmount = net amount paid}.
 */
public record TravelClaimFinanceApproveRequest(
        BigDecimal approvedNetClaim,
        BigDecimal deductionAmount,
        String deductionReason,
        String remarks,
        java.util.List<Long> actualRoadLegIds
) {
    public TravelClaimFinanceApproveRequest(BigDecimal approvedNetClaim, BigDecimal deductionAmount, String deductionReason, String remarks) {
        this(approvedNetClaim, deductionAmount, deductionReason, remarks, java.util.List.of());
    }
}
