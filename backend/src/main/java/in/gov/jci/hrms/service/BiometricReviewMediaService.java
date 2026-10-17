package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * The one deliberate exception to FaceTemplateService's "no face image is ever received, stored or
 * logged" contract: a short encrypted liveness clip, captured only for a REMOTE-mode enrolment,
 * readable only by the one reviewer assigned to it, and hard-deleted (not merely soft-marked) the
 * moment that review is decided. Off by default (BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED) - standard
 * enrolment never touches this class. A separate failsafe ({@link BiometricReviewMediaPurgeOrchestrator})
 * purges any clip whose review is never decided.
 */
@Service
@Transactional(readOnly = true)
public class BiometricReviewMediaService {

    public record MediaLookup(String storageKey, Long assignedReviewerId) {
    }

    private final JdbcTemplate jdbc;
    private final DocumentStorageService storage;
    private final BiometricTemplateCrypto crypto;
    private final BiometricReviewPolicyService policyService;
    private final AttendanceAuditService auditService;

    public BiometricReviewMediaService(JdbcTemplate jdbc, DocumentStorageService storage, BiometricTemplateCrypto crypto,
                                        BiometricReviewPolicyService policyService, AttendanceAuditService auditService) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.crypto = crypto;
        this.policyService = policyService;
        this.auditService = auditService;
    }

    /** Only the authenticated employee's own PENDING_REVIEW REMOTE enrolment may receive media, and only while the feature flag is on. */
    @Transactional
    public void attach(Long employeeId, byte[] mediaBytes, String mediaType) {
        if (!policyService.current().remoteReviewMediaEnabled()) {
            throw new BusinessRuleViolationException("BIOMETRIC_REVIEW_MEDIA_DISABLED: remote-enrolment review media is not enabled on this system");
        }
        List<Long> ids = jdbc.queryForList("SELECT id FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE' "
                + "AND enrollment_mode = 'REMOTE' AND review_status = 'PENDING_REVIEW'", Long.class, employeeId);
        if (ids.isEmpty()) {
            throw new BusinessRuleViolationException("BIOMETRIC_REVIEW_MEDIA_NOT_APPLICABLE: no pending REMOTE enrolment to attach review media to");
        }
        String key = "biometric-review-media/" + employeeId + "/" + UUID.randomUUID() + "." + sanitizeExtension(mediaType);
        try {
            storage.store(key, crypto.encrypt(mediaBytes));
        } catch (IOException e) {
            throw new IllegalStateException("Could not store biometric review media", e);
        }
        jdbc.update("UPDATE employee_face_templates SET review_media_key = ?, review_media_captured_at = now() WHERE id = ?", key, ids.get(0));
        auditService.record("BIOMETRIC_REVIEW_MEDIA_CAPTURED", employeeId, employeeId, null, "FACE_TEMPLATE", String.valueOf(ids.get(0)), "CAPTURED", null);
    }

    public MediaLookup lookup(Long employeeId) {
        List<MediaLookup> rows = jdbc.query("SELECT review_media_key, assigned_reviewer_id FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE'",
                (rs, i) -> new MediaLookup(rs.getString(1), (Long) rs.getObject(2)), employeeId);
        return rows.isEmpty() ? new MediaLookup(null, null) : rows.get(0);
    }

    /** Only the reviewer assigned to this employee's review may read the clip; returns decrypted bytes. */
    public byte[] read(Long employeeId, Long requestingReviewerId) {
        MediaLookup lookup = lookup(employeeId);
        if (lookup.storageKey() == null) {
            throw new BusinessRuleViolationException("BIOMETRIC_REVIEW_MEDIA_NOT_FOUND: no review media is attached for this employee");
        }
        if (!requestingReviewerId.equals(lookup.assignedReviewerId())) {
            throw new BusinessRuleViolationException("BIOMETRIC_REVIEW_MEDIA_NOT_ASSIGNED: only the assigned reviewer may view this clip - claim the review first");
        }
        try {
            return crypto.decrypt(storage.read(lookup.storageKey()));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read biometric review media", e);
        }
    }

    /** Hard-deletes any attached media the moment a review is decided (approve/reject/suspend) - never retained beyond the decision. */
    @Transactional
    public void purgeForEmployee(Long employeeId) {
        List<String> keys = jdbc.queryForList("SELECT review_media_key FROM employee_face_templates WHERE employee_id = ? AND status = 'ACTIVE' "
                + "AND review_media_key IS NOT NULL", String.class, employeeId);
        for (String key : keys) {
            purgeKey(key);
        }
        jdbc.update("UPDATE employee_face_templates SET review_media_key = NULL, review_media_purged_at = now() WHERE employee_id = ? AND status = 'ACTIVE' "
                + "AND review_media_key IS NOT NULL", employeeId);
    }

    void purgeKey(String key) {
        try {
            storage.purge(new DocumentStorageService.PurgeRequest(key, UUID.randomUUID()));
        } catch (IOException e) {
            throw new IllegalStateException("Could not purge biometric review media", e);
        }
    }

    private static String sanitizeExtension(String mediaType) {
        String ext = mediaType == null ? "" : mediaType.replaceAll("[^a-zA-Z0-9]", "").toLowerCase();
        return ext.isBlank() ? "bin" : ext.substring(0, Math.min(ext.length(), 10));
    }
}
