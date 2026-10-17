package in.gov.jci.hrms.entity;

/**
 * personal_particulars_change_requests.status. Allowed transitions (enforced
 * in PersonalParticularsChangeRequestService, not here), a deliberately
 * simpler state machine than CpfDisputeStatus's (no assignment/clarification
 * round trip - HR either approves or rejects what the employee submitted):
 * <pre>
 *   PENDING -> APPROVED
 *   PENDING -> REJECTED
 *   PENDING -> WITHDRAWN
 * </pre>
 * All three are terminal - none of them ever transitions elsewhere.
 */
public enum PersonalParticularsChangeRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    WITHDRAWN
}
