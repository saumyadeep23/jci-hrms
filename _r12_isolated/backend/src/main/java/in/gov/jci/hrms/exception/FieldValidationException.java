package in.gov.jci.hrms.exception;

import java.util.List;

/**
 * A request failed field-level validation that Bean Validation cannot express (it depends on the stored record, e.g. "only the
 * name parts that changed are checked"). Rendered by {@link GlobalExceptionHandler} exactly like a Bean Validation failure -
 * HTTP 400 with the same {@code fieldErrors} shape - so the frontend maps both to the same inline messages.
 */
public class FieldValidationException extends RuntimeException {

    private final List<FieldErrorDetail> fieldErrors;

    public FieldValidationException(List<FieldErrorDetail> fieldErrors) {
        super(fieldErrors.stream().map(e -> e.field() + ": " + e.message()).reduce((a, b) -> a + "; " + b).orElse("Validation failed"));
        this.fieldErrors = List.copyOf(fieldErrors);
    }

    public List<FieldErrorDetail> getFieldErrors() {
        return fieldErrors;
    }
}
