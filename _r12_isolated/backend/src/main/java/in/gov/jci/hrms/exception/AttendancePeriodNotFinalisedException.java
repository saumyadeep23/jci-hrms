package in.gov.jci.hrms.exception;

/**
 * Payroll asked for attendance of a period that has no authoritative FINALISED snapshot (or the employee/day is missing from it). Payroll fails closed with this stable
 * business error - it never falls back to raw daily rows, punches or leave data.
 */
public class AttendancePeriodNotFinalisedException extends BusinessRuleViolationException {

    public static final String CODE = "ATTENDANCE_PERIOD_NOT_FINALISED";

    public AttendancePeriodNotFinalisedException(String message) {
        super(CODE + ": " + message);
    }
}
