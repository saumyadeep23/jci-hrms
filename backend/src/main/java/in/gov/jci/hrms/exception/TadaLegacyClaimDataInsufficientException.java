package in.gov.jci.hrms.exception;

/**
 * Raised unconditionally by {@code TadaClaimService.verifyByHr()} - a deliberate retirement of
 * automated ceiling verification for the legacy {@code TadaClaim}/{@code TourRequest} model, not a
 * recoverable one-off validation failure. That model carries only one HR-supplied city class and one
 * hours-away value for the whole tour, with no day-wise or multi-city journey/stay structure; the
 * five-table TA/DA policy model requires resolving each calendar day (and, for multi-city tours, each
 * city) independently, which this claim type cannot supply. Modeled on
 * {@link LeaveRouteConfigurationException}'s pattern (falls through to the same generic 400 handler)
 * but kept as its own type since the root cause here is structural/permanent, not a missing policy row.
 */
public class TadaLegacyClaimDataInsufficientException extends BusinessRuleViolationException {
    public TadaLegacyClaimDataInsufficientException(String message) {
        super(message);
    }
}
