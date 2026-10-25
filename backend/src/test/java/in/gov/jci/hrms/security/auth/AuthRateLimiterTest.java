package in.gov.jci.hrms.security.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** VAPT remediation (RVAPT-H1/SEC-015): the IP-level throttle backing AuthController.login/PublicPasswordController.forgot/PublicActivationController.activate. */
class AuthRateLimiterTest {

    private final AuthRateLimiter limiter = new AuthRateLimiter();

    @Test
    void allowsUpToTheConfiguredLimitWithinAWindow() {
        String key = limiter.windowedKey("login", "203.0.113.5", Duration.ofMinutes(15));

        for (int i = 1; i <= 5; i++) {
            assertThat(limiter.tryAcquire(key, 5)).as("attempt %d of 5", i).isTrue();
        }
    }

    @Test
    void rejectsOnceTheLimitIsExceeded() {
        String key = limiter.windowedKey("login", "203.0.113.5", Duration.ofMinutes(15));

        for (int i = 1; i <= 5; i++) {
            limiter.tryAcquire(key, 5);
        }

        assertThat(limiter.tryAcquire(key, 5)).isFalse();
    }

    @Test
    void differentClientKeys_areTrackedIndependently() {
        Duration window = Duration.ofMinutes(15);
        String keyA = limiter.windowedKey("login", "203.0.113.5", window);
        String keyB = limiter.windowedKey("login", "203.0.113.9", window);

        for (int i = 1; i <= 5; i++) {
            limiter.tryAcquire(keyA, 5);
        }

        assertThat(limiter.tryAcquire(keyA, 5)).isFalse();
        assertThat(limiter.tryAcquire(keyB, 5)).isTrue();
    }

    @Test
    void differentActions_areTrackedIndependently_evenForTheSameClient() {
        Duration window = Duration.ofHours(1);
        String loginKey = limiter.windowedKey("login", "203.0.113.5", window);
        String forgotKey = limiter.windowedKey("forgot-password", "203.0.113.5", window);

        for (int i = 1; i <= 5; i++) {
            limiter.tryAcquire(loginKey, 5);
        }

        assertThat(limiter.tryAcquire(loginKey, 5)).isFalse();
        assertThat(limiter.tryAcquire(forgotKey, 5)).isTrue();
    }

    @Test
    void windowedKey_changesOncePerWindow() {
        // Two calls within the same process tick fall in the same fixed window and must produce the
        // same key - this is what makes the counter actually shared across requests in that window.
        String first = limiter.windowedKey("login", "203.0.113.5", Duration.ofMinutes(15));
        String second = limiter.windowedKey("login", "203.0.113.5", Duration.ofMinutes(15));

        assertThat(first).isEqualTo(second);
    }
}
