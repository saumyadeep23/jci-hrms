package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.util.List;

/** Payroll Workspace TDS tab - GET /v1/payroll/tds/employees/{employeeId}. ytdTotal sums, per month, overrideOverriddenAmount when that month has an override, else postedTdsAmount. */
public record TdsYtdResponse(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String financialYear,
        List<TdsMonthlyRowResponse> months,
        BigDecimal ytdTotal) {
}
