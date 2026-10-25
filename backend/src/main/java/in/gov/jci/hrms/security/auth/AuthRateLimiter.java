package in.gov.jci.hrms.security.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * VAPT remediation (RVAPT-H1/SEC-015): per-client-IP fixed-window counter for the
 * pre-authentication endpoints (login, forgot-password, activation) that cannot otherwise be
 * throttled by LoginAuthService's own DB-backed per-account lockout (ApplicationUser -
 * {@code failed_login_attempts}/{@code locked_until}), because a forgot-password/activation
 * request may not correspond to an existing account at all.
 *
 * <p>In-memory (Caffeine) by design, same tradeoff this app already makes for pincode/IFSC
 * lookups (application.yml spring.cache.caffeine) - counters reset on restart and are not shared
 * across ECS tasks if this service is ever scaled to more than one instance. That is an accepted
 * limitation for the current single-task dev deployment (see VAPT_REMEDIATION_SUMMARY.md); a
 * multi-instance production rollout should move this to a shared store (e.g. the existing RDS
 * instance, or a dedicated rate-limit table) instead of widening this class's scope now.
 */
@Component
public class AuthRateLimiter {

    private final Cache<String, AtomicInteger> counters;

    public AuthRateLimiter() {
        this.counters = Caffeine.newBuilder()
                // One entry per distinct (bucket, window-start) key; each key's own TTL is applied by
                // the caller passing a fresh key per window - see tryAcquire's javadoc.
                .expireAfterWrite(Duration.ofHours(1))
                .maximumSize(100_000)
                .build();
    }

    /**
     * True if this call is within the allowed quota for {@code bucketKey} during {@code window};
     * false if the quota is already exhausted. The window is a fixed (not sliding) one: the
     * caller is expected to fold the current window's start time into {@code bucketKey} itself
     * (see {@link #windowedKey}) so a new window starts counting from zero rather than the
     * counter growing without bound.
     */
    public boolean tryAcquire(String bucketKey, int maxAttemptsPerWindow) {
        AtomicInteger counter = counters.get(bucketKey, key -> new AtomicInteger(0));
        return counter.incrementAndGet() <= maxAttemptsPerWindow;
    }

    /** Folds the current fixed window's start (truncated to {@code window}) into the key so each new window starts a fresh counter. */
    public String windowedKey(String action, String clientKey, Duration window) {
        long windowMillis = window.toMillis();
        long windowStart = (System.currentTimeMillis() / windowMillis) * windowMillis;
        return action + ":" + clientKey + ":" + windowStart;
    }
}
