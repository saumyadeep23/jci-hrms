package in.gov.jci.hrms.entity;

/**
 * Employee and dependent gender. TRANSGENDER is treated exactly like OTHER by gender-restricted leave rules
 * (those compare against MALE / FEMALE only) until HR issues a separate transgender-specific leave rule.
 */
public enum Gender {
    MALE,
    FEMALE,
    OTHER,
    PREFER_NOT_TO_SAY,
    TRANSGENDER
}
