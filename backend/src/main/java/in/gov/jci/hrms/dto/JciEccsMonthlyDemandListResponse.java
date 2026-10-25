package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** A submitted JCIECCS salary-month demand with status derived from the linked payroll batch. */
public record JciEccsMonthlyDemandListResponse(Long id, int salaryYear, int salaryMonth, String cycleCode,
                                                BigDecimal totalExpectedAmount, Instant submittedAt,
                                                String financialYear, String initiatedByCode, String initiatedByName,
                                                String status, String statusDescription, Long payrollBatchId,
                                                String payrollBatchNo, boolean withdrawAllowed) { }
