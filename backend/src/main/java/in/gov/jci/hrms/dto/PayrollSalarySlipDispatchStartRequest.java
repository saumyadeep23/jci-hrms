package in.gov.jci.hrms.dto;

import java.util.List;

/** POST /api/v1/payroll/batches/{batchId}/salary-slip-dispatch/start body - null/empty employeeIds dispatches to every employee in the batch. */
public record PayrollSalarySlipDispatchStartRequest(List<Long> employeeIds) {
}
