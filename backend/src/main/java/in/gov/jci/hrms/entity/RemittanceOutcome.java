package in.gov.jci.hrms.entity;

/** SUCCESS/FAILURE require evidence and can finalize an attempt (the first one wins, write-once); UNKNOWN never finalizes and never permits retry. */
public enum RemittanceOutcome {
    SUCCESS,
    FAILURE,
    UNKNOWN
}
