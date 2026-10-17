package in.gov.jci.hrms.exception;

/**
 * Raised when TA2's day-wise DA calculation cannot even determine its away-span's boundaries (the
 * leg governing the start or end instant has no time-of-day recorded) - a whole-claim block, not a
 * per-day {@code incompleteInput} flag, since no day-wise minute count can be trusted at all.
 * Modeled on {@link LeaveRouteConfigurationException}'s pattern (falls through to the same generic
 * 400 handler).
 */
public class TravelClaimCalculationBlockedException extends BusinessRuleViolationException {
    public TravelClaimCalculationBlockedException(String message) {
        super(message);
    }
}
