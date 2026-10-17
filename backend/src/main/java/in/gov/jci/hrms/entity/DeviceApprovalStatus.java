package in.gov.jci.hrms.entity;

/**
 * ALMS operational gap #3 - device registration lifecycle, extended by the biometric/device
 * anti-spoofing gate feature. PENDING_APPROVAL was renamed to PENDING_REVIEW (V237, data migrated)
 * to match the review-state naming used consistently across device and biometric review; REJECTED
 * and SUSPENDED are new. REVOKED stays terminal - re-registering the same deviceIdentifier is a
 * new POST, not a status transition.
 */
public enum DeviceApprovalStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    SUSPENDED,
    REVOKED
}
