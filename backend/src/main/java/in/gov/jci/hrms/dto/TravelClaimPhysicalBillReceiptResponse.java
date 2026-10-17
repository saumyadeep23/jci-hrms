package in.gov.jci.hrms.dto;

import java.time.Instant;

/** TA4: one claim's physical-document custody state, for the HR Bill Receipt workspace detail view. */
public record TravelClaimPhysicalBillReceiptResponse(
        Long claimId,
        String claimRef,
        String employeeCode,
        String employeeName,
        String status,

        String physicalBillStatus,
        Instant physicalBillStatusAt,
        String physicalBillStatusByEmployeeCode,
        String physicalBillRemarks,

        Instant physicalBillCheckCompletedAt,
        String physicalBillCheckCompletedByEmployeeCode,

        Instant submittedAt,
        Long version
) {}
