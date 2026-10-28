package in.gov.jci.hrms.entity;

/** The seven reference categories named in the Medical Bill Workspace requirements. */
public enum MedicalRateCategory {
    CONSULTATION,
    ACCOMMODATION,
    INVESTIGATION,
    PROCEDURE,
    PACKAGE,
    AYURVEDA,
    SPECTACLES,
    /** MED-12A: pharmacy/medicine expenses. No medicine rate chart exists today, so this will
     * very likely resolve NO_RATE_MASTER_MATCH in MedicalClaimAdmissibilityService - an honest,
     * legitimate outcome (ordinary medicine reimbursement is typically actual-cost, not
     * rate-slab-based), not a defect. Category and rate-master matching are separate concepts. */
    MEDICINE
}
