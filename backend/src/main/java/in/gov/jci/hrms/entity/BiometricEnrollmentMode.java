package in.gov.jci.hrms.entity;

/**
 * How a face template was captured (V238, employee_face_templates.enrollment_mode). STANDARD is
 * always embedding-only - no image/video ever reaches the server. REMOTE may additionally attach
 * a short encrypted review clip for the one assigned reviewer (feature-flagged, off by default -
 * see BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED in attendance_engine_policy).
 */
public enum BiometricEnrollmentMode {
    STANDARD,
    REMOTE
}
