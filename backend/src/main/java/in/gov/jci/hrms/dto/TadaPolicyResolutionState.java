package in.gov.jci.hrms.dto;

/**
 * Shared fail-closed outcome for every TA/DA policy-table resolution (journey, road, local-tour,
 * outstation, DA-duration). Mirrors the state machine {@code TadaJourneyEntitlementAdapter} already
 * used for LTC, generalized across all five authoritative tables.
 */
public enum TadaPolicyResolutionState {
    /** No active TA/DA policy effective as of the business date. */
    NOT_CONFIGURED,
    /** A policy exists but the specific row/combination cannot be resolved unambiguously. */
    UNRESOLVED,
    /** A row was found but it marks this grade/mode/class/vehicle as not entitled. */
    NON_ADMISSIBLE,
    /** A fully-described case (duration, basis, etc.) that the stored policy rows simply don't cover. */
    POLICY_CONFIGURATION_GAP,
    /** Exactly one matching, active, admissible row was found. */
    RESOLVED
}
