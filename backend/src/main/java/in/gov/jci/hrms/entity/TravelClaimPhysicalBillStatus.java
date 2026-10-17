package in.gov.jci.hrms.entity;

/**
 * TA4: HR Bill Section's physical-document custody state for a {@link TravelClaim} - whether the
 * employee's signed physical Claim Bill and original invoices/tickets have reached HR. Orthogonal
 * to {@link TravelClaimStatus}: recording, revoking, or confirming this never changes the claim's
 * workflow status - only the dedicated "forward to Finance" action does that (transitioning
 * SUBMITTED -&gt; HR_APPROVED), and only once this status is RECEIVED.
 */
public enum TravelClaimPhysicalBillStatus {
    PENDING,
    RECEIVED,
    NOT_RECEIVED
}
