package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** TA5: one row of the Finance Bill Examination workspace list/search. */
public record TravelClaimFinanceWorkspaceItem(
        Long claimId,
        String claimRef,
        String employeeCode,
        String employeeName,
        String designation,
        String officeName,
        String status,
        String financeBillStatus,
        BigDecimal grandTotal,
        BigDecimal advanceReceived,
        BigDecimal suggestedNetClaim,
        BigDecimal financeApprovedNetClaim,
        BigDecimal financeNetPayableAmount,
        Instant submittedAt,
        Instant hrForwardedAt,
        Instant financeBillStatusAt
) {}
