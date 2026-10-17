package in.gov.jci.hrms.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Admin-facing orchestration for biometric-enrolment review (list/claim/decide/view-media), sitting
 * above FaceTemplateService's lifecycle transitions and BiometricReviewMediaService's media handling.
 * Every decision here also purges any attached review media immediately (REMOTE enrolment media is
 * never retained past a decision - see BiometricReviewMediaService's class javadoc) and records a
 * narrative audit event via AttendanceAuditService, alongside the entity-level audit log that
 * employee_face_templates would carry if it were a JPA entity (it is raw-JDBC by design - see
 * FaceTemplateService).
 */
@Service
@Transactional(readOnly = true)
public class BiometricReviewService {

    private final FaceTemplateService faceTemplateService;
    private final BiometricReviewMediaService mediaService;
    private final AttendanceAuditService auditService;

    public BiometricReviewService(FaceTemplateService faceTemplateService, BiometricReviewMediaService mediaService, AttendanceAuditService auditService) {
        this.faceTemplateService = faceTemplateService;
        this.mediaService = mediaService;
        this.auditService = auditService;
    }

    public List<FaceTemplateService.BiometricQueueRow> listQueue() {
        return faceTemplateService.listQueue();
    }

    public Optional<FaceTemplateService.BiometricStatus> statusFor(Long employeeId) {
        return faceTemplateService.statusDetail(employeeId);
    }

    @Transactional
    public void approve(Long employeeId, Long reviewerId) {
        faceTemplateService.approve(employeeId, reviewerId);
        mediaService.purgeForEmployee(employeeId);
        auditService.record("BIOMETRIC_APPROVED", reviewerId, employeeId, null, "FACE_TEMPLATE", null, "APPROVED", null);
    }

    @Transactional
    public void reject(Long employeeId, Long reviewerId, String reason) {
        faceTemplateService.reject(employeeId, reviewerId, reason);
        mediaService.purgeForEmployee(employeeId);
        auditService.record("BIOMETRIC_REJECTED", reviewerId, employeeId, null, "FACE_TEMPLATE", null, "REJECTED", reason);
    }

    @Transactional
    public void suspend(Long employeeId, Long reviewerId, String reason) {
        faceTemplateService.suspend(employeeId, reviewerId, reason);
        auditService.record("BIOMETRIC_SUSPENDED", reviewerId, employeeId, null, "FACE_TEMPLATE", null, "SUSPENDED", reason);
    }

    @Transactional
    public void requireReRegistration(Long employeeId, Long reviewerId) {
        faceTemplateService.requireReRegistration(employeeId, reviewerId);
        mediaService.purgeForEmployee(employeeId);
        auditService.record("BIOMETRIC_RE_REGISTRATION_REQUIRED", reviewerId, employeeId, null, "FACE_TEMPLATE", null, "RE_REGISTRATION_REQUIRED", null);
    }

    @Transactional
    public void claim(Long employeeId, Long reviewerId) {
        faceTemplateService.claimRemoteReview(employeeId, reviewerId);
        auditService.record("BIOMETRIC_REVIEW_CLAIMED", reviewerId, employeeId, null, "FACE_TEMPLATE", null, "CLAIMED", null);
    }

    /** SYSTEM_ADMIN-only at the controller layer - a stuck/abandoned claim needs reassigning without waiting for the failsafe purge. */
    @Transactional
    public void reassign(Long employeeId, Long newReviewerId, Long actingAdminId) {
        faceTemplateService.reassignRemoteReview(employeeId, newReviewerId);
        auditService.record("BIOMETRIC_REVIEW_REASSIGNED", actingAdminId, employeeId, null, "FACE_TEMPLATE", null, "REASSIGNED", "newReviewer=" + newReviewerId);
    }

    public byte[] viewMedia(Long employeeId, Long requestingReviewerId) {
        byte[] bytes = mediaService.read(employeeId, requestingReviewerId);
        auditService.record("BIOMETRIC_REVIEW_MEDIA_VIEWED", requestingReviewerId, employeeId, null, "FACE_TEMPLATE", null, "VIEWED", null);
        return bytes;
    }
}
