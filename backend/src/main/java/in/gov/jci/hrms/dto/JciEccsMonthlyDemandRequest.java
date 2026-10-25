package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Month selected by a JCIECCS official before creating the payroll demand. */
public record JciEccsMonthlyDemandRequest(@NotNull @Min(2000) Integer salaryYear,
                                          @NotNull @Min(1) @Max(12) Integer salaryMonth) { }
