package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** TA4: one row of the HR Bill Receipt workspace list/search. */
public record TravelClaimPhysicalBillWorkspaceItem(
        Long claimId,
        String claimRef,
        String employeeCode,
        String employeeName,
        String designation,
        String officeName,
        String status,
        String physicalBillStatus,
        BigDecimal grandTotal,
        Instant createdAt,
        Instant submittedAt,
        Instant physicalBillStatusAt,
        Instant physicalBillCheckCompletedAt,
        String financeBillStatus,
        String financeReturnReason
) {}
