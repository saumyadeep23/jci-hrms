package in.gov.jci.hrms.entity;

/** MED-6: Finance's examination/sanction checkpoint for a Bill-Section-forwarded medical claim. */
public enum MedicalFinanceBillStatus {
    PENDING_EXAMINATION,
    UNDER_EXAMINATION,
    RETURNED_TO_BILL_SECTION,
    SANCTIONED
}
