package in.gov.jci.hrms.exception;

/**
 * Thrown when a workforce-separation lifecycle transition is invalid (wrong status,
 * self-approval, future effective date, etc.). Maps to HTTP 422 by GlobalExceptionHandler,
 * keeping the base BusinessRuleViolationException at 400 for all other call-sites.
 */
public class WorkforceSeparationStateException extends BusinessRuleViolationException {
    public WorkforceSeparationStateException(String message) {
        super(message);
    }
}
