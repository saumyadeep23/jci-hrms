package in.gov.jci.hrms.entity;

/** payroll_batch_calculation_attempts.status - matches its DB CHECK constraint exactly. INITIATED/RUNNING are "live" (uq_calc_attempt_live enforces at most one per batch); every TDS action and a new calculate() reject with CalculationInProgressException while one is live. */
public enum PayrollBatchCalculationAttemptStatus {
    INITIATED,
    RUNNING,
    COMPLETED,
    FAILED
}
