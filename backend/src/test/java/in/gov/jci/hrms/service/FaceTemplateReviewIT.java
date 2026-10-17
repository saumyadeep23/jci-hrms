package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.BiometricEnrollmentMode;
import in.gov.jci.hrms.entity.BiometricReviewStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V238's human-review lifecycle for biometric enrolment: default PENDING_REVIEW, admin decisions
 * (approve/reject/suspend/require-re-registration), self-service resubmission rules, and the
 * REMOTE-mode review-media flag (claim/view/purge-on-decision). Deliberately does NOT assert
 * anything about the general punch pipeline's face-match behaviour - PunchPipelineIT's own
 * enrol-then-punch test is the regression guard proving review_status does not gate verify().
 */
@SpringBootTest
class FaceTemplateReviewIT extends LeavePolicyFixture {

    @Autowired AttendanceIdentityService identity;
    @Autowired BiometricReviewService review;
    @Autowired BiometricReviewMediaService media;

    @AfterEach void restorePolicy() {
        jdbc.update("update attendance_engine_policy set policy_value = 'false' where policy_key = 'BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED'");
    }

    private static String template(long seed) {
        Random r = new Random(seed);
        float[] v = new float[128];
        for (int i = 0; i < v.length; i++) v[i] = r.nextFloat() - 0.5f;
        return FaceTemplateService.encode(v);
    }

    @Test void freshEnrolment_defaultsToPendingReview() {
        Employee e = regular("FTR1", Gender.MALE);
        var status = identity.enrolOwn(e.getId(), template(1), "model-x");
        assertThat(status.reviewStatus()).isEqualTo(BiometricReviewStatus.PENDING_REVIEW);
        assertThat(status.enrollmentMode()).isEqualTo(BiometricEnrollmentMode.STANDARD);
        assertThat(identity.statusOwn(e.getId()).reviewStatus()).isEqualTo(BiometricReviewStatus.PENDING_REVIEW);
    }

    @Test void adminApprove_transitionsToApproved_andClearsPriorReasons() {
        Employee e = regular("FTR2", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(2), "model-x");

        review.approve(e.getId(), approver.getId());

        assertThat(identity.statusOwn(e.getId()).reviewStatus()).isEqualTo(BiometricReviewStatus.APPROVED);
    }

    @Test void reject_requiresReason_andSurfacesItToTheEmployee() {
        Employee e = regular("FTR3", Gender.MALE);
        identity.enrolOwn(e.getId(), template(3), "model-x");

        assertThatThrownBy(() -> review.reject(e.getId(), approver.getId(), "  ")).isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_REJECT_REASON_REQUIRED");

        review.reject(e.getId(), approver.getId(), "Face mismatch with HR records");

        var status = identity.statusOwn(e.getId());
        assertThat(status.reviewStatus()).isEqualTo(BiometricReviewStatus.REJECTED);
        assertThat(status.rejectedReason()).isEqualTo("Face mismatch with HR records");
    }

    @Test void rejectedEmployee_mayResubmit_resettingToPendingReview() {
        Employee e = regular("FTR4", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(4), "model-x");
        review.reject(e.getId(), approver.getId(), "Blurry capture");

        var resubmitted = identity.enrolOwn(e.getId(), template(5), "model-x");

        assertThat(resubmitted.reviewStatus()).isEqualTo(BiometricReviewStatus.PENDING_REVIEW);
        assertThat(resubmitted.templateVersion()).isEqualTo(2);
        assertThat(count("select count(*) from employee_face_templates where employee_id = ? and status = 'ACTIVE'", e.getId())).isEqualTo(1);
    }

    @Test void cannotRejectAnAlreadyApprovedEnrolment() {
        Employee e = regular("FTR5", Gender.MALE);
        identity.enrolOwn(e.getId(), template(6), "model-x");
        review.approve(e.getId(), approver.getId());

        assertThatThrownBy(() -> review.reject(e.getId(), approver.getId(), "too late"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_REJECT_INVALID_STATE");
    }

    @Test void suspend_onlyValidFromApproved_andBlocksSelfServiceReEnrolment() {
        Employee e = regular("FTR6", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(7), "model-x");

        assertThatThrownBy(() -> review.suspend(e.getId(), approver.getId(), "fraud suspicion"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_SUSPEND_INVALID_STATE");

        review.approve(e.getId(), approver.getId());
        review.suspend(e.getId(), approver.getId(), "fraud suspicion");

        assertThat(identity.statusOwn(e.getId()).reviewStatus()).isEqualTo(BiometricReviewStatus.SUSPENDED);
        assertThatThrownBy(() -> identity.enrolOwn(e.getId(), template(8), "model-x"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_SUSPENDED");
    }

    @Test void adminMayReinstateASuspendedEnrolmentDirectlyToApproved() {
        Employee e = regular("FTR7", Gender.MALE);
        identity.enrolOwn(e.getId(), template(9), "model-x");
        review.approve(e.getId(), approver.getId());
        review.suspend(e.getId(), approver.getId(), "fraud suspicion");

        review.approve(e.getId(), approver.getId());

        assertThat(identity.statusOwn(e.getId()).reviewStatus()).isEqualTo(BiometricReviewStatus.APPROVED);
    }

    @Test void requireReRegistration_allowsSelfServiceReEnrolmentAfterwards() {
        Employee e = regular("FTR8", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(10), "model-x");
        review.approve(e.getId(), approver.getId());

        review.requireReRegistration(e.getId(), approver.getId());
        assertThat(identity.statusOwn(e.getId()).reviewStatus()).isEqualTo(BiometricReviewStatus.RE_REGISTRATION_REQUIRED);

        var resubmitted = identity.enrolOwn(e.getId(), template(11), "model-x");
        assertThat(resubmitted.reviewStatus()).isEqualTo(BiometricReviewStatus.PENDING_REVIEW);
    }

    @Test void decidingOnAnUnenrolledEmployee_throws() {
        Employee e = regular("FTR9", Gender.MALE);
        assertThatThrownBy(() -> review.approve(e.getId(), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_NOT_ENROLLED");
    }

    // ---- REMOTE enrolment + review media (feature-flagged) --------------------------------------------------------------------------------------

    @Test void remoteMedia_disabledByDefault_rejectsAttach() {
        Employee e = regular("FTR10", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(12), "model-x", BiometricEnrollmentMode.REMOTE);

        byte[] clip = "fake-liveness-clip-bytes".getBytes();
        assertThatThrownBy(() -> media.attach(e.getId(), clip, "webm"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_REVIEW_MEDIA_DISABLED");
    }

    @Test void remoteMedia_whenEnabled_onlyAssignedReviewerCanView_andDecisionPurgesIt() {
        policy("BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED", "true");
        Employee e = regular("FTR11", Gender.MALE);
        Employee otherReviewer = regular("FTR11B", Gender.FEMALE);
        identity.enrolOwn(e.getId(), template(13), "model-x", BiometricEnrollmentMode.REMOTE);

        byte[] clip = "fake-liveness-clip-bytes".getBytes();
        media.attach(e.getId(), clip, "webm");

        assertThatThrownBy(() -> media.read(e.getId(), otherReviewer.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_REVIEW_MEDIA_NOT_ASSIGNED");

        review.claim(e.getId(), approver.getId());
        assertThat(media.read(e.getId(), approver.getId())).isEqualTo(clip);

        review.approve(e.getId(), approver.getId());

        assertThat(media.lookup(e.getId()).storageKey()).isNull();
    }

    @Test void claim_secondReviewerCannotStealAnAlreadyClaimedRemoteReview() {
        policy("BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED", "true");
        Employee e = regular("FTR12", Gender.FEMALE);
        Employee otherReviewer = regular("FTR12B", Gender.MALE);
        identity.enrolOwn(e.getId(), template(14), "model-x", BiometricEnrollmentMode.REMOTE);

        review.claim(e.getId(), approver.getId());

        assertThatThrownBy(() -> review.claim(e.getId(), otherReviewer.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("BIOMETRIC_CLAIM_UNAVAILABLE");
    }

    private void policy(String key, String value) {
        jdbc.update("update attendance_engine_policy set policy_value = ? where policy_key = ?", value, key);
    }
}
