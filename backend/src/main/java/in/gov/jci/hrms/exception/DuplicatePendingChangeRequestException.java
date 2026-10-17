package in.gov.jci.hrms.exception;

/**
 * An employee already has a PENDING PersonalParticularsChangeRequest for the
 * same particularType - a distinct 409 (Conflict) rather than the generic
 * 400 every other BusinessRuleViolationException maps to, since the request
 * is well-formed and the conflict is with existing in-progress state. Same
 * pattern as DuplicatePendingRegularizationException/DuplicateDisputeException.
 */
public class DuplicatePendingChangeRequestException extends BusinessRuleViolationException {

    public DuplicatePendingChangeRequestException(String message) {
        super(message);
    }
}
