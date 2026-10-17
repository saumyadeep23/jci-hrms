package in.gov.jci.hrms.exception;

/**
 * A generic (non-governed) edit was attempted against a PIMS domain whose migrated baseline is VERIFIED_LOCKED. A distinct 409
 * (the request is well-formed; it conflicts with the permanently protected baseline). Same pattern as DuplicatePendingChangeRequestException.
 */
public class VerifiedDomainLockedException extends BusinessRuleViolationException {

    public VerifiedDomainLockedException(String message) {
        super(message);
    }
}
