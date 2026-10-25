package in.gov.jci.hrms.entity;

/**
 * payroll_salary_slip_dispatch_jobs.status (V243; PARTIALLY_COMPLETED added V244 for the async rework
 * - see PayrollSalarySlipDispatchService). IN_PROGRESS is this job's "running" state; COMPLETED means
 * every recipient sent; FAILED means every recipient failed; PARTIALLY_COMPLETED means a mix of both.
 */
public enum PayrollSalarySlipDispatchStatus {
    QUEUED,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    PARTIALLY_COMPLETED
}
