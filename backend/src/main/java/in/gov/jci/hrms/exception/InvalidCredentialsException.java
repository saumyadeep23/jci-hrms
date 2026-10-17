package in.gov.jci.hrms.exception;

/** Deliberately generic (401) - the message is always identical regardless of *why* login failed (unknown email, wrong password, inactive account, no credential set up yet). Never construct this with a reason-specific message. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
