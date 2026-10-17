package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** TA5: one claim's Finance Bill Examination state, for the workspace detail view/drawer. */
public record TravelClaimFinanceDetailResponse(
        Long claimId,
        String claimRef,
        String employeeCode,
        String employeeName,
        String designation,
        String officeName,
        String status,

        LocalDate tourStartDate,
        LocalDate tourEndDate,
        String tourNature,
        String fromStation,
        String toStation,
        BigDecimal advanceReceived,

        Long calculationSnapshotId,
        Integer calculationSnapshotVersion,
        BigDecimal journeyComponentTotal,
        BigDecimal roadComponentTotal,
        BigDecimal localTourComponentTotal,
        BigDecimal accommodationComponentTotal,
        BigDecimal daComponentTotal,
        BigDecimal grandTotal,
        BigDecimal suggestedNetClaim,

        String physicalBillStatus,
        Instant physicalBillStatusAt,
        String physicalBillStatusByEmployeeCode,
        Instant physicalBillCheckCompletedAt,

        String financeBillStatus,
        Instant financeBillStatusAt,
        String financeBillStatusByEmployeeCode,
        String financeExaminationNote,
        String financeReturnReason,
        BigDecimal financeApprovedNetClaim,
        BigDecimal financeDeductionAmount,
        String financeDeductionReason,
        BigDecimal financeNetPayableAmount,

        TravelClaimFinancePaymentStatus payment,

        Instant submittedAt,
        Long version
) {}
