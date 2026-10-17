package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/**
 * TA5: read-only view of the {@code ClaimSupplementaryBill} created on Finance approval -
 * payment preparation/approval/release/correction itself happens on the existing
 * {@code /api/v1/claims-bill/supplementary-bills} screen, never here. Deliberately excludes bank
 * account details - masked/reference-safe information only.
 */
public record TravelClaimFinancePaymentStatus(
        Long supplementaryBillId,
        String status,
        boolean payeeVerified,
        String makerEmployeeCode,
        String authorizerEmployeeCode,
        String paymentReference,
        LocalDate paymentDate,
        String failureReason,
        String correctionReference,
        Instant updatedAt
) {}
