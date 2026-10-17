package in.gov.jci.hrms.entity;

/**
 * CREATE: configure a post as an authority for a scope (a brand-new open-ended row).
 * DEASSIGN: end-date an existing {@link PostAuthorityConfiguration} row (targetConfigurationId).
 * A DEASSIGN request never deletes the target row - it only sets its effectiveTo.
 */
public enum PostAuthorityConfigurationRequestType {
    CREATE,
    DEASSIGN
}
