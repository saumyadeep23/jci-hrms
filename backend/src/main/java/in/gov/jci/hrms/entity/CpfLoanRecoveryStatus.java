package in.gov.jci.hrms.entity;

/**
 * Derived (not stored) recovery-health classification for a CPF loan's Head 30/31 payroll recovery -
 * computed in {@link in.gov.jci.hrms.dto.CpfLoanApplicationResponse#from} from calendar-months elapsed
 * since disbursement versus installments actually recovered (recoveredInstallments +
 * recoveredInterestInstallments). There is no per-month expected-recovery schedule table in this system
 * (see CpfLoanController's Recovery Schedule tab javadoc), so this is a loan-level health signal, not a
 * month-by-month reconciliation - it cannot distinguish "one month's recovery was partial" from "one
 * month's recovery was skipped entirely".
 */
public enum CpfLoanRecoveryStatus {
    /** Not yet DISBURSED, or terminal (REJECTED/no disbursement) - payroll recovery does not apply. */
    NOT_APPLICABLE,
    /** Both phases fully recovered (recoveryPhase == CLOSED) or settled directly (isPreclosed). */
    RECOVERED,
    /** Recovered installments are at or ahead of the calendar-months-elapsed expectation. */
    CURRENT,
    /** Exactly one recovery cycle behind the calendar-months-elapsed expectation - may simply mean this month's payroll batch has not run yet. */
    DUE_THIS_MONTH,
    /** Two or more recovery cycles behind the calendar-months-elapsed expectation. */
    OVERDUE,
    /** Historical instalment counters disagree with recent salary recovery evidence. */
    RECONCILIATION_REQUIRED
}
