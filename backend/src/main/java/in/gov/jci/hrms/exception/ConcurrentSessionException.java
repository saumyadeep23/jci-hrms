package in.gov.jci.hrms.exception;

/**
 * Thrown by LoginAuthService when credentials are valid but the account already has an active
 * session (single-active-session policy - see AuthSessionService). Unlike
 * InvalidCredentialsException, this message is deliberately specific: the caller has already
 * proven they know the password, so naming the real reason does not leak anything an attacker
 * couldn't already infer, and the user needs to know a security email was sent.
 */
public class ConcurrentSessionException extends RuntimeException {

    public ConcurrentSessionException() {
        super("You already have an active session. A security notification has been sent to your registered email address.");
    }
}
