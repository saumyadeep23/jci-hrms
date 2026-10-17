package in.gov.jci.hrms.security.auth;

/**
 * Server-authoritative password policy - the frontend may mirror this for UX, but this is the
 * only place that actually enforces it. Deliberately permissive on character composition (no
 * required-uppercase/digit/symbol rule) so a long passphrase is always acceptable; length is what
 * this policy actually gates. Never trims or otherwise normalizes the candidate before validating
 * or hashing it - a password's leading/trailing whitespace is significant.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public enum Result {
        VALID,
        TOO_SHORT,
        TOO_LONG,
        BLANK,
        MISMATCH
    }

    public static Result validate(String password, String confirmation) {
        if (password == null || password.isEmpty()) {
            return Result.BLANK;
        }
        if (password.length() < MIN_LENGTH) {
            return Result.TOO_SHORT;
        }
        if (password.length() > MAX_LENGTH) {
            return Result.TOO_LONG;
        }
        if (!password.equals(confirmation)) {
            return Result.MISMATCH;
        }
        return Result.VALID;
    }
}
