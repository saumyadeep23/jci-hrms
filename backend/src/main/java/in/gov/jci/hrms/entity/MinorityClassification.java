package in.gov.jci.hrms.entity;

/**
 * National Religious Minority classification - always derived from
 * ReligionMaster.minorityClassification, never stored/editable directly on
 * Employee. See Employee.deriveNationalMinorityClassification(): a null
 * religion (not yet recorded) resolves to NOT_DETERMINABLE, never
 * NON_MINORITY - unknown/undisclosed employees must never be silently
 * counted as non-minority in reporting.
 */
public enum MinorityClassification {
    MINORITY,
    NON_MINORITY,
    NOT_DETERMINABLE
}
