package in.gov.jci.hrms.entity;

/**
 * Workflow status of a {@link TravelClaim} (TA/DA guided-submission claim, part of the
 * unified "TA/DA &amp; LTC Claims" employee area - LTC-type claims continue via the existing
 * {@link LtcApplication} pipeline).
 *
 * <p>Full target state machine: DRAFT -&gt; SUBMITTED -&gt; HR_VERIFIED -&gt; HR_APPROVED -&gt;
 * FINANCIALLY_APPROVED, with RETURNED_FOR_CORRECTION, HR_REJECTED, FINANCIALLY_REJECTED and
 * CANCELLED as other valid outcomes. Only DRAFT, SUBMITTED and CANCELLED are reachable by the
 * employee-portal code introduced so far (TA1); HR_VERIFIED/HR_APPROVED/RETURNED_FOR_CORRECTION/
 * HR_REJECTED are reserved for the Bill Section workbench phase (TA4), and
 * FINANCIALLY_APPROVED/FINANCIALLY_REJECTED for the Finance approval phase (TA5). The DB CHECK
 * constraint is widened by each phase's own migration as its transitions are implemented - see
 * V209 for the current subset.
 */
public enum TravelClaimStatus {
    DRAFT,
    SUBMITTED,
    RETURNED_FOR_CORRECTION,
    HR_VERIFIED,
    HR_APPROVED,
    HR_REJECTED,
    FINANCIALLY_APPROVED,
    FINANCIALLY_REJECTED,
    CANCELLED
}
