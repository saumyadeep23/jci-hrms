package in.gov.jci.hrms.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/** Reads the DB-driven engine policy (attendance_engine_policy). Every threshold the punch pipeline uses comes from here; none is hard-coded in Java. */
@Service
@Transactional(readOnly = true)
public class AttendancePolicyService {

    /** One consistent read of the policy for a request (a batch sync reads it once). The last 4 fields (V239) are consumed only by BiometricAttendanceGateService, not the general punch pipeline. */
    public record Policy(boolean faceRequired, BigDecimal faceThreshold, boolean deviceBindingRequired, int clockSkewFlagSeconds, int futureRejectSeconds,
                         int duplicateWindowSeconds, int shiftMarginMinutes, int identityCacheTtlHours, int maxBatchSize,
                         int biometricChallengeTtlSeconds, int biometricChallengeRateLimitPerMinute, boolean biometricLivenessRequired, boolean biometricAttestationRequired) {

        /** Documented defaults - identical to the V120/V239 seed - used only when a key is missing. */
        public static Policy defaults() {
            return new Policy(false, new BigDecimal("0.85"), false, 300, 3600, 60, 240, 72, 200, 60, 10, true, true);
        }
    }

    private final JdbcTemplate jdbc;

    public AttendancePolicyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Policy current() {
        Map<String, String> values = new HashMap<>();
        jdbc.query("SELECT policy_key, policy_value FROM attendance_engine_policy", rs -> {
            values.put(rs.getString(1), rs.getString(2));
        });
        Policy d = Policy.defaults();
        return new Policy(
                Boolean.parseBoolean(values.getOrDefault("FACE_VERIFICATION_REQUIRED", String.valueOf(d.faceRequired()))),
                new BigDecimal(values.getOrDefault("FACE_MATCH_THRESHOLD", d.faceThreshold().toPlainString())),
                Boolean.parseBoolean(values.getOrDefault("DEVICE_BINDING_REQUIRED", String.valueOf(d.deviceBindingRequired()))),
                Integer.parseInt(values.getOrDefault("CLOCK_SKEW_FLAG_SECONDS", String.valueOf(d.clockSkewFlagSeconds()))),
                Integer.parseInt(values.getOrDefault("FUTURE_PUNCH_REJECT_SECONDS", String.valueOf(d.futureRejectSeconds()))),
                Integer.parseInt(values.getOrDefault("DUPLICATE_PUNCH_WINDOW_SECONDS", String.valueOf(d.duplicateWindowSeconds()))),
                Integer.parseInt(values.getOrDefault("SHIFT_ATTRIBUTION_MARGIN_MINUTES", String.valueOf(d.shiftMarginMinutes()))),
                Integer.parseInt(values.getOrDefault("IDENTITY_CACHE_TTL_HOURS", String.valueOf(d.identityCacheTtlHours()))),
                Integer.parseInt(values.getOrDefault("MAX_BATCH_SYNC_SIZE", String.valueOf(d.maxBatchSize()))),
                Integer.parseInt(values.getOrDefault("BIOMETRIC_CHALLENGE_TTL_SECONDS", String.valueOf(d.biometricChallengeTtlSeconds()))),
                Integer.parseInt(values.getOrDefault("BIOMETRIC_CHALLENGE_RATE_LIMIT_PER_MINUTE", String.valueOf(d.biometricChallengeRateLimitPerMinute()))),
                Boolean.parseBoolean(values.getOrDefault("BIOMETRIC_LIVENESS_REQUIRED", String.valueOf(d.biometricLivenessRequired()))),
                Boolean.parseBoolean(values.getOrDefault("BIOMETRIC_ATTESTATION_REQUIRED", String.valueOf(d.biometricAttestationRequired()))));
    }
}
