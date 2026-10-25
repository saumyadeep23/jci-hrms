package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** JSON contract used by the Payroll Workspace Salary Register filters and exports. */
public record SalaryRegisterQueryRequest(
        @JsonProperty("financial_year") String financialYear,
        @JsonProperty("from_month_year") String fromMonthYear,
        @JsonProperty("to_month_year") String toMonthYear,
        @JsonProperty("regional_office_ids") List<String> regionalOfficeIds,
        @JsonProperty("salary_head_components") List<String> salaryHeadComponents,
        @JsonProperty("batch_status") String batchStatus,
        @JsonProperty("page") Integer page,
        @JsonProperty("limit") Integer limit,
        @JsonProperty("employee_id") Long employeeId) {
}
