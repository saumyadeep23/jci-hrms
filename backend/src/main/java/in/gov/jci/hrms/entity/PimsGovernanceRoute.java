package in.gov.jci.hrms.entity;

/** Post-verification governance route a PIMS field/domain resolves to (P6 section 6). */
public enum PimsGovernanceRoute {
    DIRECT_SELF_UPDATE,
    CHANGE_REQUEST,
    RESTRICTED_CHANGE_REQUEST,
    SPECIALISED_WORKFLOW,
    WORKFLOW_CONTROLLED,
    SYSTEM_CONTROLLED,
    VIEW_ONLY,
    REPORT_DISCREPANCY,
    PERMANENTLY_LOCKED
}
