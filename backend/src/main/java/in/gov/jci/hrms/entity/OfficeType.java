package in.gov.jci.hrms.entity;

public enum OfficeType {
    HEAD_OFFICE,
    REGIONAL_OFFICE,
    WAREHOUSE,
    /** Requires a non-null parentRoId pointing to a REGIONAL_OFFICE row (V270 trigger-enforced). */
    SUBORDINATE_OFFICE
}
