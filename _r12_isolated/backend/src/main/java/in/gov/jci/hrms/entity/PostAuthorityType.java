package in.gov.jci.hrms.entity;

/**
 * POST-08: the five post-based authority types resolved by PostAuthorityResolver.
 * The authority HOLDER is never stored against these - only the sanctioned post that
 * currently carries the authority (see PostAuthorityConfiguration); the holder is derived
 * at read time from post_incumbency.
 */
public enum PostAuthorityType {
    /** Organisation-wide; exactly one effective configured post. */
    HEAD_OF_ORGANISATION,
    /** A configured post may cover one or more departments (one config row per department covered). */
    DIRECTOR,
    /** Department-scoped; multiple eligible posts may be configured per department, ranked by hodPrecedence. */
    HOD,
    /** Scoped to one regional office/region. */
    REGIONAL_MANAGER,
    /** Scoped to one DPC. */
    DPC_MANAGER
}
