package in.gov.jci.hrms.entity;

/** salary_tds_entries.status - matches its DB CHECK constraint exactly. PREPARED -> APPROVED on approve(); reopen() returns an APPROVED entry to PREPARED (with a mandatory-reason audit row) for re-preparation. */
public enum SalaryTdsEntryStatus {
    PREPARED,
    APPROVED
}
