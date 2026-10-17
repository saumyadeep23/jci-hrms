package in.gov.jci.hrms.entity;

/**
 * Human-review lifecycle of an enrolled face template (V238, employee_face_templates.review_status).
 * NOT_REGISTERED is deliberately absent - it is the derived state when an employee has no template
 * row at all, never a stored value (see FaceTemplateService/AttendanceIdentityService).
 */
public enum BiometricReviewStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    SUSPENDED,
    RE_REGISTRATION_REQUIRED
}
