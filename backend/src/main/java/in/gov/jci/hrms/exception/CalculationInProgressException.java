package in.gov.jci.hrms.exception;

/** A payroll batch has a live (INITIATED/RUNNING) PayrollBatchCalculationAttempt - every TDS action (prepare/approve/reopen/finalize) and a new calculate() both reject with this until it resolves. More specific than BusinessRuleViolationException (its supertype) - mapped to 409 in GlobalExceptionHandler, same pattern as handlePredecessorPayrollUnfinalized. */
public class CalculationInProgressException extends BusinessRuleViolationException {

    public CalculationInProgressException(String message) {
        super(message);
    }
}
