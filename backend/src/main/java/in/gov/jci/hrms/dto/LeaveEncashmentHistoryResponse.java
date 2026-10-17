package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveEncashmentApplication;

import java.math.BigDecimal;
import java.time.Instant;
import in.gov.jci.hrms.entity.EncashmentPaymentRoute;

/**
 * Month/year-wise sanction history row (LeaveEncashmentService.listHistory()) - only ever built for
 * a finalized (SANCTIONED or REJECTED) application. voucherRefNo is synthesized ("ELE-{id}"), not a
 * persisted field - this schema has no separate finance voucher-numbering system.
 */
public record LeaveEncashmentHistoryResponse(
        Long id,
        String voucherRefNo,
        Long employeeId,
        String employeeCode,
        String fullName,
        String designation,
        BigDecimal elDaysClaimed,
        BigDecimal basicPay,
        BigDecimal daRateApplied,
        BigDecimal grossAmount,
        BigDecimal sanctionedGrossAmount,
        BigDecimal tdsAmount,
        BigDecimal netAmount,
        EncashmentPaymentRoute paymentRoute,
        Integer scheduledPayrollYear,
        Integer scheduledPayrollMonth,
        BigDecimal arrearAmount,
        boolean arrearSettled,
        Instant hrApprovedAt,
        String hrApprovedByName,
        String hrApprovedByDesignation,
        Instant financeApprovedAt,
        Long financeApprovedByEmployeeId,
        String financeApprovedByName,
        String financeApprovedByDesignation,
        Instant financeRecalledAt,
        String financeRecallReason,
        String status
) {
    public static LeaveEncashmentHistoryResponse from(LeaveEncashmentApplication entity, BigDecimal basicPay, String status) {
        Employee employee = entity.getEmployee();
        return new LeaveEncashmentHistoryResponse(
                entity.getId(),
                "ELE-" + entity.getId(),
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                employee.getDesignation() != null ? employee.getDesignation().getTitle() : null,
                entity.getElDaysClaimed(),
                basicPay,
                entity.getDaRateApplied(),
                entity.getGrossAmount(),
                entity.getFinanceSanctionedGrossAmount(), entity.getFinanceTdsAmount(), entity.getFinanceNetAmount(), entity.getFinancePaymentRoute(), entity.getScheduledPayrollYear(), entity.getScheduledPayrollMonth(),
                entity.getArrearAmount(),
                entity.isArrearSettled(),
                entity.getHrApprovedAt(),
                entity.getHrApprovedBy() != null ? entity.getHrApprovedBy().getFullName() : null, entity.getHrApprovedBy() != null && entity.getHrApprovedBy().getDesignation() != null ? entity.getHrApprovedBy().getDesignation().getTitle() : null,
                entity.getFinanceApprovedAt(),
                entity.getFinanceApprovedBy() != null ? entity.getFinanceApprovedBy().getId() : null, entity.getFinanceApprovedBy() != null ? entity.getFinanceApprovedBy().getFullName() : null, entity.getFinanceApprovedBy() != null && entity.getFinanceApprovedBy().getDesignation() != null ? entity.getFinanceApprovedBy().getDesignation().getTitle() : null,
                entity.getFinanceRecalledAt(), entity.getFinanceRecallReason(),
                status);
    }
}
