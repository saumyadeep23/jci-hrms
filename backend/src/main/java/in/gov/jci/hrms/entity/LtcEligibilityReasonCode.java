package in.gov.jci.hrms.entity;

/** Deterministic reason codes emitted by the LTC eligibility engine. */
public enum LtcEligibilityReasonCode {

    // INELIGIBLE decisions
    EMPLOYEE_NOT_FOUND,
    EMPLOYEE_NOT_ACTIVE,
    SERVICE_REQUIREMENT_NOT_MET,
    EMPLOYMENT_CATEGORY_NOT_ELIGIBLE,
    FRESH_RECRUIT_HOME_TOWN_ONLY,       // fresh recruit may only use Home Town, not Anywhere in India
    EL_ENCASHMENT_NOT_APPLICABLE,       // always emitted when EL encashment is requested — JCI override
    HOME_TOWN_LTC_NOT_ELIGIBLE,         // resolved Home Town falls within an excluded metropolitan area

    // POLICY_UNRESOLVED decisions
    HOME_TOWN_FACT_MISSING,             // PIMS Core permanent address absent
    RULE_NOT_EFFECTIVE,                 // no ACTIVE rule for the given evaluation date
    RULE_APPLICABILITY_UNRESOLVED,      // authority_confirmed or jci_applicability_confirmed = false
    PIMS_CORE_PREREQUISITE_MISSING,     // required PIMS fact unavailable
    SPECIAL_DISPENSATION_EXPIRED,       // referenced temporary relaxation has passed effective_to
    SPECIAL_DISPENSATION_UNRESOLVED,    // conflicting active dispensations; no deterministic precedence
    CONFLICTING_RULE_VERSIONS,          // two ACTIVE rules with overlapping effective dates (data corruption guard)
    CONFLICTING_POLICY_RULES,           // same as CONFLICTING_RULE_VERSIONS; used by resolveMandatoryRule
    MALFORMED_RULE_PARAMETERS,          // parameters JSONB cannot be parsed or is missing required keys
    POLICY_PARAMETER_MALFORMED,         // alias used by resolveMandatoryRule for parameter errors
    POLICY_NOT_APPROVED,                // rule record is in DRAFT status / not yet approved
    CONFIGURATION_INCOMPLETE,           // policy authority or rule record is in DRAFT status

    // ELIGIBLE — informational context codes
    ORDINARY_REGIME,
    FRESH_RECRUIT_REGIME_APPLICABLE,
    FRESH_RECRUIT_HOME_TOWN_OCCASION,           // current fresh-recruit occasion is LTC-Home Town
    FRESH_RECRUIT_ANYWHERE_IN_INDIA_OCCASION,   // current fresh-recruit occasion is LTC-Anywhere in India (years 4 & 8)
    FRESH_RECRUIT_ANNUAL_ENTITLEMENT_LAPSES,    // documentary: unused fresh-recruit annual entitlement lapses, no carry-forward
    CARRY_FORWARD_AUTOMATIC,
    ADVANCE_WINDOW_APPLICABLE,
    ADVANCE_SANCTION_APPLICABLE
}
