package in.gov.jci.hrms.exception;

/**
 * Statutory EL/HPL moved after the terminal candidate was frozen/verified (TERMINAL_LEAVE_BALANCE_CHANGED). A BusinessRuleViolation (4xx), but
 * transactional callers declare noRollbackFor so that the revocation of the stale certificate is committed together with the refusal.
 */
public class TerminalLeaveBalanceChangedException extends BusinessRuleViolationException {
    public TerminalLeaveBalanceChangedException(String detail) { super("TERMINAL_LEAVE_BALANCE_CHANGED: " + detail); }
}
