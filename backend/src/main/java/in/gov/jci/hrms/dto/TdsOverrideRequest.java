package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TaxOverrideScope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * POST /v1/payroll/tds/employees/{employeeId}/override body. The @Size bound here is a fast
 * client-facing 400 only - the authoritative check is TdsService re-trimming and re-checking
 * overrideReason against the real DB CHECK chk_override_reason_minlen (>= 10 chars AFTER TRIM, V69/
 * B117), since whitespace padding could otherwise satisfy this raw-length annotation but still fail
 * the DB constraint as an unhandled 500.
 */
public record TdsOverrideRequest(
        @NotBlank String financialYear,
        int payrollMonth,
        int payrollYear,
        @NotNull BigDecimal calculatedAmount,
        @NotNull BigDecimal overriddenAmount,
        @NotBlank @Size(min = 10, max = 500) String overrideReason,
        @NotNull TaxOverrideScope scope) {
}
