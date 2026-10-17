package in.gov.jci.hrms.entity;

public enum LeaveApplicationStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    CANCELLED,
    /** Policy 14: the sanctioned leave was converted into another kind - accounting reversed, history kept; superseded by the application that references it. */
    CONVERTED
}
