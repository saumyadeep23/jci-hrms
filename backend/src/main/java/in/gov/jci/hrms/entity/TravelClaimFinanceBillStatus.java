package in.gov.jci.hrms.entity;

/**
 * TA5: Finance Bill Examination, Approval, and Payment Recording workspace's own orthogonal
 * status for a {@link TravelClaim} - separate from {@link TravelClaimStatus}, exactly as
 * {@link TravelClaimPhysicalBillStatus} is orthogonal for TA4. Only claims with
 * {@code TravelClaimStatus.HR_APPROVED} are Finance-actionable; reaching {@code APPROVED} here is
 * what drives the claim's own status to {@code TravelClaimStatus.FINANCIALLY_APPROVED}.
 */
public enum TravelClaimFinanceBillStatus {
    PENDING_EXAMINATION,
    UNDER_EXAMINATION,
    RETURNED_TO_HR,
    APPROVED
}
