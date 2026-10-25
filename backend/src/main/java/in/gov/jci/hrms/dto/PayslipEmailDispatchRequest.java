package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Context-based salary-slip email dispatch contract for the Payroll Workspace. */
public record PayslipEmailDispatchRequest(
        @JsonProperty("dispatch_type") String dispatchType,
        @JsonProperty("employee_id") Long employeeId,
        @JsonProperty("cycle_year") Integer cycleYear,
        @JsonProperty("cycle_month") Integer cycleMonth,
        @JsonProperty("regional_office_id") String regionalOfficeId) { }
