package in.gov.jci.hrms.entity;

/**
 * Business domains of the PIMS migrated-data take-on (P6). Verification and locking are per domain - there is
 * deliberately no whole-employee "locked" flag. The catalogue is derived from the existing PIMS data model and
 * is subject to JCI confirmation (BCR: final verification-domain catalogue); specialised domain models
 * (Bank, Qualification, Family/Nominee, ...) are referenced, never duplicated.
 */
public enum PimsVerificationDomain {
    PERSONAL_BIODATA("Personal / Bio-data"),
    ADDRESS("Address"),
    SOCIAL_STATUTORY("Social / Statutory Profile"),
    BANK("Bank"),
    QUALIFICATION("Qualification"),
    PAST_SERVICE("Past Service"),
    FAMILY_NOMINEE("Family / Nominee"),
    SERVICE_POSTING("Current Service / Posting Reconciliation");

    private final String label;

    PimsVerificationDomain(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
