package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.BiometricEnrollmentMode;
import in.gov.jci.hrms.entity.BiometricReviewStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Facial identity - ENGINE CONTRACT. enrolment -> template storage -> capture -> comparison -> threshold -> accept/reject -> audit.
 *
 * What the server holds is a TEMPLATE: a fixed-length embedding vector (float32, big-endian, base64) produced ON DEVICE by the biometric model. No face image is ever
 * received, stored or logged here (REMOTE-mode review media, when the feature flag allows it, is handled separately by BiometricReviewMediaService and is never this
 * class's concern), and the template of an employee is only ever enrolled for the AUTHENTICATED employee (the caller passes the principal's id, never a body value). A
 * malformed, zero or non-finite vector, a dimension mismatch, or a missing template fails safe - it can never produce MATCHED. The template column is encrypted at rest
 * (BiometricTemplateCrypto, AES-256-GCM) - transparent to every method here, and backwards-compatible with any pre-V238 plaintext row.
 *
 * The comparison is cosine similarity against a DB-configured threshold (attendance_engine_policy.FACE_MATCH_THRESHOLD). The embedding MODEL itself (its accuracy,
 * liveness/anti-spoofing, false-accept/false-reject rates) is an EXTERNAL BIOMETRIC PROVIDER concern and is NOT accepted by this class - see the acceptance document.
 * Nothing biometric appears in ordinary API responses or in logs.
 *
 * {@code review_status} (V238) is a SEPARATE human-review lifecycle layered on top of the above, gating admission into the biometric attendance gate
 * (BiometricAttendanceGateService) only - it deliberately does not change what verify()/activeTemplateBytes()/activeVersion() accept, so the pre-existing general punch
 * pipeline and offline identity cache are unaffected by it.
 */
@Service
@Transactional(readOnly = true)
public class FaceTemplateService {

    public static final int MIN_DIMENSION = 32;
    public static final int MAX_DIMENSION = 2048;

    public enum Result { MATCHED, MISMATCH, TEMPLATE_MISSING, PROBE_INVALID }

    public record Verification(Result result, BigDecimal score) {
    }

    /** {@code enrolled=false} means NOT_REGISTERED - a derived state (no row at all), never stored. */
    public record BiometricStatus(boolean enrolled, String employeeCode, String employeeName, Integer templateVersion, BiometricReviewStatus reviewStatus,
                                   BiometricEnrollmentMode enrollmentMode, String rejectedReason, String suspendedReason, Long reviewedByEmployeeId,
                                   Instant reviewedAt, Long assignedReviewerId, Instant enrolledAt) {
    }

    public record BiometricQueueRow(Long employeeId, String employeeCode, String employeeName, Integer templateVersion, BiometricReviewStatus reviewStatus,
                                     BiometricEnrollmentMode enrollmentMode, Long assignedReviewerId, Instant enrolledAt) {
    }

    private final JdbcTemplate jdbc;
    private final BiometricTemplateCrypto crypto;

    public FaceTemplateService(JdbcTemplate jdbc, BiometricTemplateCrypto crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    /** Standard (embedding-only) enrolment - the only mode self-service callers used before V238. */
    @Transactional
    public int enrol(Long employeeId, String templateBase64, String modelId, Long enrolledByEmployeeId) {
        return enrol(employeeId, templateBase64, modelId, enrolledByEmployeeId, BiometricEnrollmentMode.STANDARD);
    }

    @Transactional
    public int enrol(Long employeeId, String templateBase64, String modelId, Long enrolledByEmployeeId, BiometricEnrollmentMode mode) {
        if (modelId == null || modelId.isBlank()) {
            throw new BusinessRuleViolationException("FACE_MODEL_REQUIRED: the biometric model that produced the template must be stated");
        }
        float[] vector = decode(templateBase64);
        if (vector == null) {
            throw new BusinessRuleViolationException("FACE_TEMPLATE_INVALID: the template is malformed (expected " + MIN_DIMENSION + ".." + MAX_DIMENSION
                    + " finite float32 values, base64)");
        }
        List<String> currentReviewStatus = jdbc.queryForList("SELECT review_status FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'",
                String.class, employeeId);
        if (!currentReviewStatus.isEmpty() && BiometricReviewStatus.valueOf(currentReviewStatus.get(0)) == BiometricReviewStatus.SUSPENDED) {
            throw new BusinessRuleViolationException(
                    "BIOMETRIC_SUSPENDED: this biometric profile is suspended - contact a SYSTEM_ADMIN or HR_ADMIN before re-enrolling");
        }
        jdbc.update("UPDATE employee_face_templates SET status = 'REVOKED', revoked_at = now(), revoked_by_employee_id = ?, revoke_reason = 'REPLACED_BY_NEW_ENROLMENT' "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", enrolledByEmployeeId, employeeId);
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(template_version), 0) + 1 FROM employee_face_templates WHERE employee_id = ?", Integer.class, employeeId);
        byte[] stored = crypto.encrypt(Base64.getDecoder().decode(templateBase64.trim()));
        jdbc.update("INSERT INTO employee_face_templates(employee_id, template, template_dimension, template_version, model_id, enrolled_by_employee_id, enrollment_mode) "
                        + "VALUES (?,?,?,?,?,?,?)",
                employeeId, stored, vector.length, next, modelId.trim(), enrolledByEmployeeId, mode.name());
        return next;
    }

    @Transactional
    public boolean revoke(Long employeeId, Long revokedByEmployeeId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("FACE_REVOKE_REASON_REQUIRED: a reason is mandatory");
        }
        return jdbc.update("UPDATE employee_face_templates SET status = 'REVOKED', revoked_at = now(), revoked_by_employee_id = ?, revoke_reason = ? "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", revokedByEmployeeId, reason.trim(), employeeId) > 0;
    }

    public Optional<Integer> activeVersion(Long employeeId) {
        List<Integer> v = jdbc.queryForList("SELECT template_version FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'", Integer.class, employeeId);
        return v.isEmpty() ? Optional.empty() : Optional.of(v.get(0));
    }

    /** The bytes handed ONLY to the authenticated employee's own approved device for the local identity cache (see AttendanceIdentityController). Decrypted transparently. */
    public Optional<byte[]> activeTemplateBytes(Long employeeId) {
        List<byte[]> v = jdbc.query("SELECT template FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'", (rs, i) -> rs.getBytes(1), employeeId);
        return v.isEmpty() ? Optional.empty() : Optional.of(crypto.decrypt(v.get(0)));
    }

    public Verification verify(Long employeeId, String probeBase64, BigDecimal threshold) {
        Optional<byte[]> stored = activeTemplateBytes(employeeId);
        if (stored.isEmpty()) {
            return new Verification(Result.TEMPLATE_MISSING, null);
        }
        float[] probe = decode(probeBase64);
        float[] template = decodeBytes(stored.get());
        if (probe == null || template == null || probe.length != template.length) {
            return new Verification(Result.PROBE_INVALID, null);
        }
        BigDecimal score = BigDecimal.valueOf(cosine(probe, template)).setScale(4, RoundingMode.HALF_UP);
        return new Verification(score.compareTo(threshold) >= 0 ? Result.MATCHED : Result.MISMATCH, score);
    }

    // ---- biometric review lifecycle (V238) ----

    /** Used by the biometric attendance gate's own check #1 - NOT by verify()/activeTemplateBytes(), see class javadoc. */
    public Optional<BiometricReviewStatus> activeReviewStatus(Long employeeId) {
        List<String> v = jdbc.queryForList("SELECT review_status FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'", String.class, employeeId);
        return v.isEmpty() ? Optional.empty() : Optional.of(BiometricReviewStatus.valueOf(v.get(0)));
    }

    public Optional<BiometricStatus> statusDetail(Long employeeId) {
        List<BiometricStatus> rows = jdbc.query(
                "SELECT e.employee_code, e.full_name, t.template_version, t.review_status, t.enrollment_mode, t.rejected_reason, t.suspended_reason, "
                        + "t.reviewed_by_employee_id, t.reviewed_at, t.assigned_reviewer_id, t.enrolled_at FROM employee_face_templates t "
                        + "JOIN employees e ON e.id = t.employee_id WHERE t.employee_id = ? AND t.status = 'ACTIVE'",
                (rs, i) -> new BiometricStatus(true, rs.getString(1), rs.getString(2), rs.getInt(3), BiometricReviewStatus.valueOf(rs.getString(4)),
                        BiometricEnrollmentMode.valueOf(rs.getString(5)), rs.getString(6), rs.getString(7), (Long) rs.getObject(8),
                        rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant(), (Long) rs.getObject(10), rs.getTimestamp(11).toInstant()),
                employeeId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public List<BiometricQueueRow> listQueue() {
        return jdbc.query("SELECT t.employee_id, e.employee_code, e.full_name, t.template_version, t.review_status, t.enrollment_mode, "
                        + "t.assigned_reviewer_id, t.enrolled_at FROM employee_face_templates t JOIN employees e ON e.id = t.employee_id "
                        + "WHERE t.status = 'ACTIVE' ORDER BY t.enrolled_at DESC",
                (rs, i) -> new BiometricQueueRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                        BiometricReviewStatus.valueOf(rs.getString(5)), BiometricEnrollmentMode.valueOf(rs.getString(6)), (Long) rs.getObject(7),
                        rs.getTimestamp(8).toInstant()));
    }

    @Transactional
    public void approve(Long employeeId, Long reviewerId) {
        BiometricReviewStatus current = requireActiveReviewStatus(employeeId);
        if (current != BiometricReviewStatus.PENDING_REVIEW && current != BiometricReviewStatus.SUSPENDED) {
            throw new BusinessRuleViolationException("BIOMETRIC_APPROVE_INVALID_STATE: cannot approve from " + current);
        }
        jdbc.update("UPDATE employee_face_templates SET review_status = 'APPROVED', reviewed_by_employee_id = ?, reviewed_at = now(), "
                + "rejected_reason = NULL, suspended_reason = NULL WHERE employee_id = ? AND status = 'ACTIVE'", reviewerId, employeeId);
    }

    @Transactional
    public void reject(Long employeeId, Long reviewerId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("BIOMETRIC_REJECT_REASON_REQUIRED: a reason is mandatory");
        }
        BiometricReviewStatus current = requireActiveReviewStatus(employeeId);
        if (current != BiometricReviewStatus.PENDING_REVIEW) {
            throw new BusinessRuleViolationException("BIOMETRIC_REJECT_INVALID_STATE: cannot reject from " + current);
        }
        jdbc.update("UPDATE employee_face_templates SET review_status = 'REJECTED', rejected_reason = ?, reviewed_by_employee_id = ?, reviewed_at = now() "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", reason.trim(), reviewerId, employeeId);
    }

    @Transactional
    public void suspend(Long employeeId, Long reviewerId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleViolationException("BIOMETRIC_SUSPEND_REASON_REQUIRED: a reason is mandatory");
        }
        BiometricReviewStatus current = requireActiveReviewStatus(employeeId);
        if (current != BiometricReviewStatus.APPROVED) {
            throw new BusinessRuleViolationException("BIOMETRIC_SUSPEND_INVALID_STATE: cannot suspend from " + current);
        }
        jdbc.update("UPDATE employee_face_templates SET review_status = 'SUSPENDED', suspended_reason = ?, reviewed_by_employee_id = ?, reviewed_at = now() "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", reason.trim(), reviewerId, employeeId);
    }

    @Transactional
    public void requireReRegistration(Long employeeId, Long reviewerId) {
        requireActiveReviewStatus(employeeId);
        jdbc.update("UPDATE employee_face_templates SET review_status = 'RE_REGISTRATION_REQUIRED', reviewed_by_employee_id = ?, reviewed_at = now() "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", reviewerId, employeeId);
    }

    /** First-to-claim: assigns the reviewer to an unclaimed REMOTE pending review, or is a no-op if already claimed by the same reviewer. */
    @Transactional
    public void claimRemoteReview(Long employeeId, Long reviewerId) {
        int updated = jdbc.update("UPDATE employee_face_templates SET assigned_reviewer_id = ? WHERE employee_id = ? AND status = 'ACTIVE' "
                        + "AND enrollment_mode = 'REMOTE' AND review_status = 'PENDING_REVIEW' AND (assigned_reviewer_id IS NULL OR assigned_reviewer_id = ?)",
                reviewerId, employeeId, reviewerId);
        if (updated == 0) {
            throw new BusinessRuleViolationException(
                    "BIOMETRIC_CLAIM_UNAVAILABLE: no unclaimed REMOTE review is pending for this employee, or it is already assigned to another reviewer");
        }
    }

    /** SYSTEM_ADMIN-only reassignment of a stuck claim (see BiometricReviewController). */
    @Transactional
    public void reassignRemoteReview(Long employeeId, Long newReviewerId) {
        int updated = jdbc.update("UPDATE employee_face_templates SET assigned_reviewer_id = ? WHERE employee_id = ? AND status = 'ACTIVE' "
                + "AND enrollment_mode = 'REMOTE' AND review_status = 'PENDING_REVIEW'", newReviewerId, employeeId);
        if (updated == 0) {
            throw new BusinessRuleViolationException("BIOMETRIC_REASSIGN_UNAVAILABLE: no REMOTE review is pending for this employee");
        }
    }

    private BiometricReviewStatus requireActiveReviewStatus(Long employeeId) {
        List<String> v = jdbc.queryForList("SELECT review_status FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'", String.class, employeeId);
        if (v.isEmpty()) {
            throw new BusinessRuleViolationException("BIOMETRIC_NOT_ENROLLED: this employee has no active biometric enrolment to review");
        }
        return BiometricReviewStatus.valueOf(v.get(0));
    }

    // ---- pure vector helpers (unit-tested) ----

    /** null when malformed: not base64, wrong length/dimension, non-finite, or all-zero. */
    public static float[] decode(String base64) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
        return decodeBytes(bytes);
    }

    static float[] decodeBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length % 4 != 0) {
            return null;
        }
        int dim = bytes.length / 4;
        if (dim < MIN_DIMENSION || dim > MAX_DIMENSION) {
            return null;
        }
        float[] v = new float[dim];
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        double norm = 0;
        for (int i = 0; i < dim; i++) {
            float f = buf.getFloat();
            if (Float.isNaN(f) || Float.isInfinite(f)) {
                return null;
            }
            v[i] = f;
            norm += (double) f * f;
        }
        return norm == 0 ? null : v;
    }

    public static String encode(float[] vector) {
        ByteBuffer buf = ByteBuffer.allocate(vector.length * 4);
        for (float f : vector) {
            buf.putFloat(f);
        }
        return Base64.getEncoder().encodeToString(buf.array());
    }

    public static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            na += (double) a[i] * a[i];
            nb += (double) b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
