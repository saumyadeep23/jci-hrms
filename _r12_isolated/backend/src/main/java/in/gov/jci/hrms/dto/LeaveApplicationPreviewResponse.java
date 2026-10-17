package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * calendarDays is the raw span (endDate - startDate + 1) regardless of leave
 * type; debitableDays is what LeaveValidationService would actually debit
 * (null when valid is false, since no meaningful figure exists). message is
 * the CCS-rule violation text when valid is false, null otherwise.
 */
public record LeaveApplicationPreviewResponse(
        BigDecimal calendarDays,
        BigDecimal debitableDays,
        boolean valid,
        String message,
        /** Stable business reason code of the rule that rejected the application (null when valid). */
        String reasonCode,
        /** Accounting consequence the policy assigns: BALANCE, NON_DEBIT or ADVANCE_HPL. */
        String accountingMode,
        /** PAID, HALF_PAY, UNPAID, SPECIAL_PAID or PAY_TREATMENT_UNCONFIRMED. */
        String payConsequence,
        boolean payrollIntegrationPending,
        java.util.List<String> warnings,
        /** The figures the rule used (superannuation date, completed months, ceiling ...): business facts only. */
        java.util.Map<String, Object> facts
) {
    public LeaveApplicationPreviewResponse(BigDecimal calendarDays, BigDecimal debitableDays, boolean valid, String message) {
        this(calendarDays, debitableDays, valid, message, null, null, null, false, java.util.List.of(), java.util.Map.of());
    }

    public LeaveApplicationPreviewResponse(BigDecimal calendarDays, BigDecimal debitableDays, boolean valid, String message, String reasonCode, String accountingMode, String payConsequence,
            boolean payrollIntegrationPending, java.util.List<String> warnings) {
        this(calendarDays, debitableDays, valid, message, reasonCode, accountingMode, payConsequence, payrollIntegrationPending, warnings, java.util.Map.of());
    }

    @SuppressWarnings("unchecked")
    public static LeaveApplicationPreviewResponse valid(BigDecimal calendarDays, BigDecimal debitableDays, in.gov.jci.hrms.service.LeavePolicyService.Outcome policy) {
        return new LeaveApplicationPreviewResponse(calendarDays, debitableDays, true, null, null, policy.accountingMode(), policy.payConsequence(), policy.payrollIntegrationPending(), policy.warnings(),
                policy.snapshot().get("facts") instanceof java.util.Map<?, ?> f ? (java.util.Map<String, Object>) f : java.util.Map.of());
    }
}
