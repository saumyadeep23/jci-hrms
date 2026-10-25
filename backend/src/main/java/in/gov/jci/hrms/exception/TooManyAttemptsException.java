package in.gov.jci.hrms.exception;

/**
 * VAPT remediation (RVAPT-H1/SEC-015): thrown by AuthRateLimiter when an auth-adjacent endpoint
 * (login, forgot-password, activation) has been called too many times from the same client in
 * the current window. Deliberately generic, same as InvalidCredentialsException - never reveals
 * the limiter's threshold/window or whether the underlying account exists.
 */
public class TooManyAttemptsException extends RuntimeException {

    public TooManyAttemptsException() {
        super("Too many attempts. Please try again later.");
    }
}
