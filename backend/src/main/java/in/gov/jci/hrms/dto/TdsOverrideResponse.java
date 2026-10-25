package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PayrollTaxOverride;
import in.gov.jci.hrms.entity.TaxOverrideScope;

import java.math.BigDecimal;
import java.time.Instant;

/** Payroll Workspace TDS tab audit history row - one append-only PayrollTaxOverride record. */
public record TdsOverrideResponse(
        Long id,
        Long employeeId,
        String financialYear,
        int payrollMonth,
        int payrollYear,
        BigDecimal calculatedAmount,
        BigDecimal overriddenAmount,
        String overrideReason,
        String appliedBy,
        TaxOverrideScope scope,
        Instant createdAt) {

    public static TdsOverrideResponse from(PayrollTaxOverride override) {
        return new TdsOverrideResponse(override.getId(), override.getEmployee().getId(), override.getFinancialYear(),
                override.getPayrollMonth(), override.getPayrollYear(), override.getCalculatedAmount(), override.getOverriddenAmount(),
                override.getOverrideReason(), override.getAppliedBy(), override.getScope(), override.getCreatedAt());
    }
}
