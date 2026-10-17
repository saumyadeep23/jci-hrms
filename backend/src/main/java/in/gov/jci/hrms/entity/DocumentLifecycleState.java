package in.gov.jci.hrms.entity;

/** Server-derived display state of one document version inside its logical chain (never client-supplied). */
public enum DocumentLifecycleState {
    /** Version 1, awaiting its first verification. */
    PENDING_INITIAL,
    /** Version &gt; 1, awaiting verification; the previous current version stays authoritative meanwhile. */
    PENDING_REPLACEMENT,
    CURRENT_VERIFIED,
    SUPERSEDED,
    REJECTED,
    /** Verified but neither current nor superseded (legacy shapes only). */
    VERIFIED
}
