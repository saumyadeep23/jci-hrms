package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;

/** DELETE /v1/payroll/tds/employees/{employeeId}/override body - the authoritative reason-length check happens in TdsService, the same way TdsOverrideRequest's own override write does. */
public record TdsCancelOverrideRequest(
        @NotBlank String financialYear,
        int payrollMonth,
        int payrollYear,
        @NotBlank String reason) {
}
