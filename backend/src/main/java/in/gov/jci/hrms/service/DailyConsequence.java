package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AttendanceDetailStatus;

import java.math.BigDecimal;

/**
 * The authoritative PAY CONSEQUENCE of one employee-day, derived in ONE place from facts Attendance and Leave already decided. Payroll never repeats this logic - it
 * consumes the finalised snapshot built from it.
 *
 * Every resolved day splits exactly ONE day into three buckets: {@code payable} (full pay), {@code halfPay} (a day on half pay) and {@code unpaid}. {@code paidAbsence} is the part of
 * {@code payable} that is an authorised paid absence (sanctioned paid leave), reported separately for the payroll-facing figures. A day that cannot be resolved carries an
 * {@code unresolvedReason} and NO amounts - it blocks finalisation instead of being guessed.
 *
 * Ownership: whether a leave is sanctioned, and its pay consequence (PAID / HALF_PAY / UNPAID / SPECIAL_PAID), is decided by Leave and only READ here; the CL -> EL -> LWP
 * cascade of a late penalty stays in AttendanceLeaveDeductionService - here only its NET outcome (an un-reversed LWP debit = half a day unpaid) is consumed.
 */
public record DailyConsequence(BigDecimal payable, BigDecimal unpaid, BigDecimal halfPay, BigDecimal paidAbsence, String unresolvedReason) {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HALF = new BigDecimal("0.50");
    private static final BigDecimal ONE = new BigDecimal("1.00");

    public boolean resolved() {
        return unresolvedReason == null;
    }

    private static DailyConsequence of(String payable, String unpaid, String halfPay, String paidAbsence) {
        return new DailyConsequence(new BigDecimal(payable), new BigDecimal(unpaid), new BigDecimal(halfPay), new BigDecimal(paidAbsence), null);
    }

    public static DailyConsequence unresolved(String reason) {
        return new DailyConsequence(null, null, null, null, reason);
    }

    /** Legacy applications without a stored consequence: the two policy-defined non-full-pay types; everything else is full pay. Used ONLY when the application carries none. */
    static String legacyDefault(String leaveTypeCode) {
        if ("LWP".equalsIgnoreCase(leaveTypeCode)) {
            return "UNPAID";
        }
        if ("HPL".equalsIgnoreCase(leaveTypeCode)) {
            return "HALF_PAY";
        }
        return "PAID";
    }

    /**
     * @param leavePay              Leave's pay consequence for the covering application (null when no leave covers the day)
     * @param lwpPenaltyUnreversed  the day carries a late-attendance penalty that fell to Leave Without Pay and has NOT been reversed (V115 NET)
     * @param regularizationRejected a regularization for this day was decided REJECTED (the missing evidence stands)
     */
    public static DailyConsequence resolve(AttendanceDetailStatus status, String leavePay, boolean lwpPenaltyUnreversed, boolean regularizationRejected) {
        return switch (status) {
            case IN_PROGRESS -> unresolved("DAY_NOT_CLOSED");
            case MISSED_PUNCH -> regularizationRejected ? of("0.00", "1.00", "0.00", "0.00") : unresolved("MISSED_PUNCH");
            case PRESENT, GRACE_APPLIED, REQUIRES_REGULARIZATION, ON_TOUR, HOLIDAY, WEEKOFF, WORKED_HOLIDAY, WORKED_WEEKOFF -> of("1.00", "0.00", "0.00", "0.00");
            case LATE_SHORT_HOURS, UNAUTHORIZED_LATE -> lwpPenaltyUnreversed ? of("0.50", "0.50", "0.00", "0.00") : of("1.00", "0.00", "0.00", "0.00");
            case ABSENT -> of("0.00", "1.00", "0.00", "0.00");
            case HALF_DAY_ABSENT -> of("0.50", "0.50", "0.00", "0.00");
            case ON_LEAVE -> switch (pay(leavePay)) {
                case "PAID", "SPECIAL_PAID" -> of("1.00", "0.00", "0.00", "1.00");
                case "HALF_PAY" -> of("0.00", "0.00", "1.00", "0.00");
                case "UNPAID" -> of("0.00", "1.00", "0.00", "0.00");
                default -> unresolved("LEAVE_PAY_TREATMENT_UNCONFIRMED");
            };
            case HALF_DAY_PRESENT -> switch (pay(leavePay)) {
                case "PAID", "SPECIAL_PAID" -> of("1.00", "0.00", "0.00", "0.50");
                case "HALF_PAY" -> of("0.50", "0.00", "0.50", "0.00");
                case "UNPAID" -> of("0.50", "0.50", "0.00", "0.00");
                default -> unresolved("LEAVE_PAY_TREATMENT_UNCONFIRMED");
            };
            case HALF_DAY_SHORT -> switch (pay(leavePay)) {
                case "PAID", "SPECIAL_PAID" -> of("0.50", "0.50", "0.00", "0.50");
                case "HALF_PAY" -> of("0.00", "0.50", "0.50", "0.00");
                case "UNPAID" -> of("0.00", "1.00", "0.00", "0.00");
                default -> unresolved("LEAVE_PAY_TREATMENT_UNCONFIRMED");
            };
        };
    }

    private static String pay(String leavePay) {
        return leavePay == null ? "UNKNOWN" : leavePay;
    }

    /** The empty day outside an employee's employment window (before joining / after separation): nothing is payable, nothing is manufactured as absence. */
    public static DailyConsequence notEmployed() {
        return new DailyConsequence(ZERO, ZERO, ZERO, ZERO, null);
    }

    public boolean sameAmounts(DailyConsequence other) {
        return other != null && resolved() == other.resolved()
                && (!resolved() || (payable.compareTo(other.payable) == 0 && unpaid.compareTo(other.unpaid) == 0 && halfPay.compareTo(other.halfPay) == 0));
    }

    static BigDecimal half() {
        return HALF;
    }

    static BigDecimal one() {
        return ONE;
    }
}
