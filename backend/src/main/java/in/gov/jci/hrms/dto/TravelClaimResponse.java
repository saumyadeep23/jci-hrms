package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** TA/DA claim state snapshot returned by all employee-portal endpoints. */
public record TravelClaimResponse(
        Long id,
        String claimRef,
        Long employeeInternalId,
        String employeeCode,
        String status,

        String priorApprovalReference,
        LocalDate priorApprovalDate,
        String purpose,
        String approvalParticulars,

        LocalDate tourStartDate,
        LocalDate tourEndDate,
        String tourNature,
        String travelMode,
        String fromStation,
        String toStation,

        BigDecimal advanceReceived,
        String claimRemarks,

        Instant createdAt,
        Instant submittedAt,
        Long version,

        /** TA4: read-only. Whether HR Bill Section has received the signed physical bill/invoices. */
        String physicalBillStatus,
        Instant physicalBillStatusAt,

        /**
         * TA5: read-only, employee-facing composite Finance stage - one of FORWARDED_TO_FINANCE,
         * UNDER_FINANCE_EXAMINATION, RETURNED_TO_HR, FINANCE_APPROVED, PAYMENT_PREPARED,
         * PAYMENT_RECORDED, or null before the claim reaches HR_APPROVED. Never exposes internal
         * Finance notes/reasons, maker/checker identities, or payment reference/bank details.
         */
        String financeStageLabel,
        Long tourRequestId
) {
    public TravelClaimResponse(Long id, String claimRef, Long employeeInternalId, String employeeCode, String status,
        String priorApprovalReference, LocalDate priorApprovalDate, String purpose, String approvalParticulars,
        LocalDate tourStartDate, LocalDate tourEndDate, String tourNature, String travelMode, String fromStation, String toStation,
        BigDecimal advanceReceived, String claimRemarks, Instant createdAt, Instant submittedAt, Long version,
        String physicalBillStatus, Instant physicalBillStatusAt, String financeStageLabel) {
        this(id,claimRef,employeeInternalId,employeeCode,status,priorApprovalReference,priorApprovalDate,purpose,approvalParticulars,
            tourStartDate,tourEndDate,tourNature,travelMode,fromStation,toStation,advanceReceived,claimRemarks,createdAt,submittedAt,
            version,physicalBillStatus,physicalBillStatusAt,financeStageLabel,null);
    }
}
