package in.gov.jci.hrms.exception;

/**
 * Fail-closed domain error from {@code PostAuthorityResolver.resolveOrThrow} - thrown when a
 * caller demands a resolved holder but the resolution is VACANT or AMBIGUOUS. Callers that only
 * want the resolution status for display (never silently choosing an approver) should use
 * {@code PostAuthorityResolver.resolve}, which returns a {@code Resolution} instead of throwing.
 *
 * <p>Deliberately separate from generic business validation, same pattern as
 * {@code LeaveRouteConfigurationException}, so bulk diagnostics never disguise a configuration
 * fault as bad user input.
 */
public class PostAuthorityResolutionException extends BusinessRuleViolationException {
    private final String reasonCode;

    public PostAuthorityResolutionException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode;
    }

    public String getReasonCode() { return reasonCode; }
}
