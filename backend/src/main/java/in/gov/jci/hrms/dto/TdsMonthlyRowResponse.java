package in.gov.jci.hrms.dto;

import java.math.BigDecimal;

/**
 * Payroll Workspace TDS tab - one financial-year month's reconciliation row. postedTdsAmount is the
 * real Head 40 amount PayrollBatchComputationService actually posted for that month (the fact); when
 * an override exists for that month, calculatedAmount/overriddenAmount are the PayrollTaxOverride
 * row's own snapshot of what the engine computed versus what Bill Section decided to charge instead -
 * shown side by side for reconciliation, not re-derived.
 */
public record TdsMonthlyRowResponse(
        int payrollMonth,
        int payrollYear,
        boolean batchExists,
        String batchStatus,
        BigDecimal postedTdsAmount,
        boolean hasOverride,
        BigDecimal overrideCalculatedAmount,
        BigDecimal overrideOverriddenAmount,
        String overrideReason) {
}
