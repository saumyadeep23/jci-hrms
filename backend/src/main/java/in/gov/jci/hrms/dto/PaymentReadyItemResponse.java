package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * One payment-ready item in the Employee Claims & Bill Workspace's inbox, aggregated read-only
 * from whichever module owns it. {@code salaryBatchEligible} is false for a payroll-inactive
 * employee (not EmployeeStatus.ACTIVE) - the frontend must not offer the salary-batch channel in
 * that case, though the backend enforces it regardless. {@code paymentChannel} is null until HR
 * Bill has decided (CEA/Leave Encashment never offer a choice - they already auto-flow into the
 * next salary batch for active employees, unchanged).
 */
public record PaymentReadyItemResponse(
        String sourceType,
        Long sourceId,
        Long employeeId,
        String employeeCode,
        String employeeName,
        BigDecimal amount,
        String reference,
        String status,
        boolean salaryBatchEligible,
        String paymentChannel
) {
}
