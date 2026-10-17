package in.gov.jci.hrms.exception;

import java.util.List;

/** Finalisation refused because unresolved items remain. The exact exceptions are carried so the caller can report them; nothing is finalised silently. */
public class AttendancePeriodBlockedException extends BusinessRuleViolationException {

    public static final String CODE = "ATTENDANCE_PERIOD_HAS_EXCEPTIONS";

    private final transient List<String> exceptions;

    public AttendancePeriodBlockedException(int total, List<String> sample) {
        super(CODE + ": " + total + " unresolved attendance item(s) block finalisation, e.g. " + String.join("; ", sample));
        this.exceptions = sample;
    }

    public List<String> getExceptions() {
        return exceptions;
    }
}
