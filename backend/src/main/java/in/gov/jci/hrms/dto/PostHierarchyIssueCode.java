package in.gov.jci.hrms.dto;

/** Reason codes for post hierarchy diagnostic findings. */
public enum PostHierarchyIssueCode {
    /** Posting cannot resolve to exactly one active office or DPC and controlling office. */
    CURRENT_POSTING_NOT_RESOLVED,
    /** Active, non-HoO post has no operational reporting parent. */
    MISSING_OP_REPORTING,
    /** The designated HoO post carries a non-null op/admin/accepting parent link. */
    HOO_HAS_PARENT,
    /** Post names itself as its own operational reporting parent. */
    SELF_REFERENCE_OP,
    /** Post names itself as its own administrative reporting parent. */
    SELF_REFERENCE_ADMIN,
    /** Post names itself as its own accepting authority. */
    SELF_REFERENCE_ACCEPT,
    /** Post participates in a cycle in the operational reporting chain. */
    CYCLE_DETECTED,
    /** A named parent post has VacancyStatus VACANT. */
    VACANT_TARGET,
    /** A named parent post has VacancyStatus ABOLISHED. */
    ABOLISHED_TARGET,
    /** A named parent post is marked inactive (active = false). */
    INACTIVE_TARGET,
}
