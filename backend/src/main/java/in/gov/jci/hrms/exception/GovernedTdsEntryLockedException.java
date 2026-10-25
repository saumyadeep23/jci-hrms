package in.gov.jci.hrms.exception;

/** TdsService.override()/cancelOverride() refuse to touch a month once a SalaryTdsEntry (PREPARED or APPROVED) exists for that employee/batch/run - corrections for a governed month go through Salary TDS Review instead. More specific than BusinessRuleViolationException (its supertype) - mapped to 409 in GlobalExceptionHandler, same pattern as handleVerifiedDomainLocked. */
public class GovernedTdsEntryLockedException extends BusinessRuleViolationException {

    public GovernedTdsEntryLockedException(String message) {
        super(message);
    }
}
