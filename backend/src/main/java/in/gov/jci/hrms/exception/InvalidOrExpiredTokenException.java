package in.gov.jci.hrms.exception;

/** A password setup/reset token that is not currently consumable (not found, expired, already used, or revoked) was presented to a mutating endpoint. Distinguishing detail belongs in the read-only status-check endpoint, not here - by the time a caller reaches complete(), the only useful signal is "this link no longer works." */
public class InvalidOrExpiredTokenException extends RuntimeException {

    public InvalidOrExpiredTokenException() {
        super("This link is invalid, expired, or has already been used.");
    }
}
