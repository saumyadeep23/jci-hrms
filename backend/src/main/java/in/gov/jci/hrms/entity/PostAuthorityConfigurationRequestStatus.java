package in.gov.jci.hrms.entity;

/**
 * Lifecycle: DRAFT -&gt; SUBMITTED -&gt; APPROVED | REJECTED | RETURNED
 *            RETURNED -&gt; SUBMITTED (maker revises and resubmits)
 *            DRAFT/SUBMITTED/RETURNED -&gt; WITHDRAWN
 */
public enum PostAuthorityConfigurationRequestStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    REJECTED,
    /** Checker sent the request back to the maker for correction; not terminal - the maker may revise and resubmit. */
    RETURNED,
    WITHDRAWN
}
