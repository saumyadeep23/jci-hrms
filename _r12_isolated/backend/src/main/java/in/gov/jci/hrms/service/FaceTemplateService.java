package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Facial identity - ENGINE CONTRACT. enrolment -> template storage -> capture -> comparison -> threshold -> accept/reject -> audit.
 *
 * What the server holds is a TEMPLATE: a fixed-length embedding vector (float32, big-endian, base64) produced ON DEVICE by the biometric model. No face image is ever
 * received, stored or logged here, and the template of an employee is only ever enrolled for the AUTHENTICATED employee (the caller passes the principal's id, never a
 * body value). A malformed, zero or non-finite vector, a dimension mismatch, or a missing template fails safe - it can never produce MATCHED.
 *
 * The comparison is cosine similarity against a DB-configured threshold (attendance_engine_policy.FACE_MATCH_THRESHOLD). The embedding MODEL itself (its accuracy,
 * liveness/anti-spoofing, false-accept/false-reject rates) is an EXTERNAL BIOMETRIC PROVIDER concern and is NOT accepted by this class - see the acceptance document.
 * Nothing biometric appears in ordinary API responses or in logs.
 */
@Service
@Transactional(readOnly = true)
public class FaceTemplateService {

    public static final int MIN_DIMENSION = 32;
    public static final int MAX_DIMENSION = 2048;

    public enum Result { MATCHED, MISMATCH, TEMPLATE_MISSING, PROBE_INVALID }

    public record Verification(Result result, BigDecimal score) {
    }

    private final JdbcTemplate jdbc;

    public FaceTemplateService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int enrol(Long employeeId, String templateBase64, String modelId, Long enrolledByEmployeeId) {
        if (modelId == null || modelId.isBlank()) {
            throw new BusinessRuleViolationException("FACE_MODEL_REQUIRED: the biometric model that produced the template must be stated");
        }
        float[] vector = decode(templateBase64);
        if (vector == null) {
            throw new BusinessRuleViolationException("FACE_TEMPLATE_INVALID: the template is malformed (expected " + MIN_DIMENSION + ".." + MAX_DIMENSION
                    + " finite float32 values, base64)");
        }
        jdbc.update("UPDATE employee_face_templates SET status = 'REVOKED', revoked_at = now(), revoked_by_employee_id = ?, revoke_reason = 'REPLACED_BY_NEW_ENROLMENT' "
                + "WHERE employee_id = ? AND status = 'ACTIVE'", enrolledByEmployeeId, employeeId);
        Integer next = jdbc.queryForObject("SELECT COALESCE(MAX(template_version), 0) + 1 FROM employee_face_templates WHERE employee_id = ?", Integer.class, employeeId);
        jdbc.update("INSERT INTO employee_face_templates(employee_id, template, template_dimension, template_version, model_id, enrolled_by_employee_id) VALUES (?,?,?,?,?,?)",
                employeeId, Base64.getDecoder().decode(templateBase64.trim()), vector.length, next, modelId.trim(), enrolledByEmployeeId);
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

    /** The bytes handed ONLY to the authenticated employee's own approved device for the local identity cache (see AttendanceIdentityController). */
    public Optional<byte[]> activeTemplateBytes(Long employeeId) {
        List<byte[]> v = jdbc.query("SELECT template FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'", (rs, i) -> rs.getBytes(1), employeeId);
        return v.isEmpty() ? Optional.empty() : Optional.of(v.get(0));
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
