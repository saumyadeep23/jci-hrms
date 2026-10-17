package in.gov.jci.hrms.dto;

/**
 * Marker shared by every Part-A policy-table resolution result
 * ({@code TadaJourneyResolution}/{@code TadaRoadResolution}/{@code TadaLocalTourResolution}/
 * {@code TadaOutstationResolution}/{@code TadaDaDurationResolution}), so TA2's orchestration can
 * aggregate "did this resolve, and why not" uniformly without knowing which of the five tables a
 * given result came from. Deliberately not implemented by {@code LtcTadaEntitlement} (LTC-shaped,
 * consumed as-is elsewhere).
 */
public interface TadaPolicyResolution {
    TadaPolicyResolutionState state();

    /** Human-readable explanation; null when {@code state() == RESOLVED}. */
    String reason();

    default boolean resolvable() {
        return state() == TadaPolicyResolutionState.RESOLVED;
    }
}
