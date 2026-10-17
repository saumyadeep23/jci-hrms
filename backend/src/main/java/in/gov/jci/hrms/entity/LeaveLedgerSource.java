package in.gov.jci.hrms.entity;

public enum LeaveLedgerSource {
    AUTO_LATE_DEDUCTION,
    COMMUTED_LEAVE_HPL_DEBIT,
    BASELINE_TAKEON,
    EL_SEMI_ANNUAL_ACCRUAL,
    EL_EOL_LAPSE_DEDUCTION,
    EL_ENCASHMENT_DEBIT,
    ATTENDANCE_PENALTY_REFUND,
    /** JoiningReportService: unavailed Joining Time credited to EL on an administrative transfer with benefit admissible, subject to the 300-day ceiling. */
    TRANSFER_JT_CONVERSION,
    /** TerminalSettlementService.approve(): DoPT Rule 39 EL/HPL encashment debited on terminal settlement approval - distinct from EL_ENCASHMENT_DEBIT (the ordinary discretionary LeaveEncashmentApplication workflow), which never applies to a separating employee's HPL and goes through its own reserve-then-finalize flow. */
    TERMINAL_ENCASHMENT
    ,MIGRATION_OPENING_BALANCE
    ,EL_AVAILMENT_DEBIT
    ,HPL_AVAILMENT_DEBIT
    ,EL_AVAILMENT_REVERSAL
    ,HPL_AVAILMENT_REVERSAL
    ,COMMUTED_LEAVE_HPL_REVERSAL
    ,HPL_SEMI_ANNUAL_ACCRUAL
    ,EL_BUFFER_RECONCILIATION
    ,EL_BUFFER_LAPSE
    ,COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION
    ,EL_ENCASHMENT_REVERSAL
    ,TERMINAL_EL_ENCASHMENT
    ,TERMINAL_HPL_ENCASHMENT
    ,TERMINAL_EL_ENCASH_REVERSAL
    ,TERMINAL_HPL_ENCASH_REVERSAL
    /** New joiner (Employee Code activation): entitlement computed from the Date of Joining, posted once per employee / head / period. */
    ,INITIAL_JOINING_CREDIT
    /** CL / RH annual Leave Card entitlement (non-accumulative, calendar year). */
    ,LEAVE_CARD_ANNUAL_CREDIT
    /** Zero-delta marker: an EL/HPL balance rolled into the next calendar-year row. */
    ,BALANCE_YEAR_CARRY_FORWARD
    /** Zero-delta, append-only audit marker linking an approved EL baseline to its separate-credit allocation. */
    ,UNIFIED_EL_RECONCILIATION
}
