package in.gov.jci.hrms.entity;

/** Reason codes returned by the R7 promotion eligibility diagnostic engine. Read-only. */
public enum EligibilityReasonCode {
    NO_APPROVED_RULE,
    RULE_WRONG_SCOPE,
    FEEDER_SCALE_NOT_IN_RULE,
    TARGET_SCALE_NOT_PERMITTED,
    CROSS_CADRE_PATH,
    NO_TARGET_CAPACITY,
    /** Employee holds no effective substantive post as-of the requested date. */
    MISSING_POST_FACTS,
    /** Employee holds multiple concurrent active incumbencies (data inconsistency). */
    AMBIGUOUS_POST_FACTS,
    /** Employee's post has no grade-segment code, or the code does not match any grade scale. */
    INCOMPLETE_EMPLOYEE_DATA,
    ELIGIBLE
}
