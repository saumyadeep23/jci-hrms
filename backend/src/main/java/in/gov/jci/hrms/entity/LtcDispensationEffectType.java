package in.gov.jci.hrms.entity;

/** Typed, deterministic effect of a special Government LTC dispensation. Only types required by current LTC-1 policy model. */
public enum LtcDispensationEffectType {
    /** Dispensation is noted in the audit trail; no algorithmic change to eligibility outcome. */
    INFORMATIONAL,
    /** Dispensation extends the normal LTC eligibility/claim window (e.g., COVID relaxation). */
    EXTEND_ELIGIBILITY_WINDOW,
    /** Dispensation permits an additional travel mode not normally covered by the ordinary rules. */
    ALLOW_TRAVEL_MODE,
    /** Dispensation overrides an ordinary destination-category restriction. */
    OVERRIDE_DESTINATION_RESTRICTION
}
