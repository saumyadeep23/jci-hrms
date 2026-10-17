package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads the two biometric-review-specific keys from the shared DB-driven attendance_engine_policy
 * table (V238). Kept separate from AttendancePolicyService.Policy, which is specifically the
 * punch-time policy record consumed by PunchIngestService - these two flags gate the remote-
 * enrolment review-media feature instead, not punch-time behaviour.
 */
@Service
@Transactional(readOnly = true)
public class BiometricReviewPolicyService {

    public record Policy(boolean remoteReviewMediaEnabled, int remoteReviewFailsafePurgeHours) {
        public static Policy defaults() {
            return new Policy(false, 72);
        }
    }

    private final JdbcTemplate jdbc;

    public BiometricReviewPolicyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Policy current() {
        Map<String, String> values = new HashMap<>();
        jdbc.query("SELECT policy_key, policy_value FROM attendance_engine_policy WHERE policy_key IN "
                + "('BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED', 'BIOMETRIC_REMOTE_REVIEW_FAILSAFE_PURGE_HOURS')",
                rs -> { values.put(rs.getString(1), rs.getString(2)); });
        Policy d = Policy.defaults();
        return new Policy(
                Boolean.parseBoolean(values.getOrDefault("BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED", String.valueOf(d.remoteReviewMediaEnabled()))),
                Integer.parseInt(values.getOrDefault("BIOMETRIC_REMOTE_REVIEW_FAILSAFE_PURGE_HOURS", String.valueOf(d.remoteReviewFailsafePurgeHours()))));
    }
}
