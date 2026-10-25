package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/** Claim Register tab: the filtered claim list plus totals for the footer row (claimed/admissible exclude HR-pending and rejected; sanctioned is payroll-stage only, matching the approved design prototype's register totals). */
public record CeaClaimRegisterResponse(
        List<CeaClaimResponse> claims,
        int totalCount,
        BigDecimal totalClaimedAmount,
        BigDecimal totalAdmissibleAmount,
        BigDecimal totalSanctionedAmount
) {
}
