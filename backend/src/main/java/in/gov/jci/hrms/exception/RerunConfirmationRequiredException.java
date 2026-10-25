package in.gov.jci.hrms.exception;

/** calculate() on an already-CALCULATED batch requires an explicit {confirmRerun: true, reason} body - this is what stops a delayed retry of the original (no-confirm) request from silently becoming a genuine rerun. Falls through to BusinessRuleViolationException's default 400 handling - a plain validation failure, not a conflict. */
public class RerunConfirmationRequiredException extends BusinessRuleViolationException {

    public RerunConfirmationRequiredException(String message) {
        super(message);
    }
}
