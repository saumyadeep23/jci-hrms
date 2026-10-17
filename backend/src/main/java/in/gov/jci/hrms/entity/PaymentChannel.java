package in.gov.jci.hrms.entity;

/**
 * How a Claims & Bill Workspace payment-ready item (TA/DA, Medical, Arrear Bill Ledger line) gets
 * paid. SALARY_BATCH is only offered when the payee is a regular, active employee - the same
 * {@code EmployeeStatus.ACTIVE} criterion {@code PayrollBatchComputationService.processBatch()}
 * itself uses to select who it processes (suspended/on-leave/on-probation/separated employees are
 * never swept by that loop, so routing one of them to SALARY_BATCH would leave the money stuck).
 * A payroll-inactive payee is always forced to SUPPLEMENTARY_BILL.
 */
public enum PaymentChannel {
    SALARY_BATCH,
    SUPPLEMENTARY_BILL
}
