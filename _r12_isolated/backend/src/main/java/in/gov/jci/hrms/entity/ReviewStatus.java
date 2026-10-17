package in.gov.jci.hrms.entity;

public enum ReviewStatus {
    VALID,
    FLAGGED_FOR_REVIEW,
    /** Evidence kept, but never counted: the server refused the punch (device / face / employee / clock). See MobilePunch.rejectionCode. */
    REJECTED
}
