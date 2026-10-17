package in.gov.jci.hrms.entity;

public enum VacancyStatus {
    VACANT,
    OCCUPIED,
    FROZEN,
    ABOLISHED,
    /** Destination seat reserved for an approved future-dated substantive movement. */
    APPROVED_PENDING,
    /** Exact seat held for a Release 09 deferred promotion; never an incumbency. */
    RESERVED_FOR_PROMOTION
}
