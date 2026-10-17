package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Failsafe for an abandoned REMOTE enrolment review: if nobody decides it (and purges any attached
 * media) within BIOMETRIC_REMOTE_REVIEW_FAILSAFE_PURGE_HOURS, this orchestrator purges the media
 * itself and flags the enrolment RE_REGISTRATION_REQUIRED so the employee can start over. Runs
 * hourly - see SchedulingConfig for the global @EnableScheduling switch.
 */
@Component
public class BiometricReviewMediaPurgeOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(BiometricReviewMediaPurgeOrchestrator.class);

    private final JdbcTemplate jdbc;
    private final BiometricReviewMediaService mediaService;
    private final BiometricReviewPolicyService policyService;
    private final AttendanceAuditService auditService;

    public BiometricReviewMediaPurgeOrchestrator(JdbcTemplate jdbc, BiometricReviewMediaService mediaService,
                                                  BiometricReviewPolicyService policyService, AttendanceAuditService auditService) {
        this.jdbc = jdbc;
        this.mediaService = mediaService;
        this.policyService = policyService;
        this.auditService = auditService;
    }

    @Scheduled(cron = "0 20 * * * *", zone = "Asia/Kolkata")
    @Transactional
    public void purgeAbandonedRemoteReviews() {
        int failsafeHours = policyService.current().remoteReviewFailsafePurgeHours();
        List<Long> employeeIds = jdbc.queryForList(
                "SELECT employee_id FROM employee_face_templates WHERE status = 'ACTIVE' AND enrollment_mode = 'REMOTE' "
                        + "AND review_status = 'PENDING_REVIEW' AND enrolled_at < now() - (? || ' hours')::interval",
                Long.class, failsafeHours);
        for (Long employeeId : employeeIds) {
            try {
                mediaService.purgeForEmployee(employeeId);
                jdbc.update("UPDATE employee_face_templates SET review_status = 'RE_REGISTRATION_REQUIRED' WHERE employee_id = ? AND status = 'ACTIVE' "
                        + "AND enrollment_mode = 'REMOTE' AND review_status = 'PENDING_REVIEW'", employeeId);
                auditService.record("BIOMETRIC_REMOTE_REVIEW_ABANDONED", null, employeeId, null, "FACE_TEMPLATE", null, "RE_REGISTRATION_REQUIRED",
                        "failsafe purge after " + failsafeHours + "h undecided");
            } catch (Exception e) {
                log.warn("Could not purge abandoned remote biometric review for employee {}: {}", employeeId, e.getMessage());
            }
        }
    }
}
