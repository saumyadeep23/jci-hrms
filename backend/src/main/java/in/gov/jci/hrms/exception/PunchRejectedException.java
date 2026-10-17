package in.gov.jci.hrms.exception;

/**
 * The server refused a punch. The evidence of the refused punch is nevertheless stored (review_status REJECTED, never counted), so a rejected event is
 * never silently discarded. The stable {@code code} is what a client (and the offline sync response) keys on.
 */
public class PunchRejectedException extends BusinessRuleViolationException {

    private final String code;

    public PunchRejectedException(String code, String message) {
        super(code + ": " + message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /** Identity / trust refusals are 403; a business-data refusal (clock, batch) is 422. */
    public boolean isForbidden() {
        return code.startsWith("FACE_") || code.startsWith("DEVICE_") || code.startsWith("EMPLOYEE_");
    }
}
