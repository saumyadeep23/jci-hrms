package in.gov.jci.hrms.entity;

/**
 * Authoritative classification for the origin of an LTC policy rule.
 *
 * <p>Do NOT label JCI decisions as DoPT rules. The advance application window,
 * advance sanction, automatic carry-forward implementation, EL encashment prohibition,
 * and Home Town fallback are JCI decisions — not DoPT mandates.
 */
public enum LtcSourceClassification {
    /** Rule derives from CCS(LTC) Rules 1988, DoPT OMs, FAQs or GoI notifications. */
    DOPT_GOI_POLICY,
    /** Rule is a JCI policy decision or operational confirmation (not a DoPT mandate). */
    JCI_POLICY_DECISION,
    /** Rule captures a JCI system data-resolution decision (e.g., PIMS Home Town fallback). */
    JCI_SYSTEM_RESOLUTION
}
