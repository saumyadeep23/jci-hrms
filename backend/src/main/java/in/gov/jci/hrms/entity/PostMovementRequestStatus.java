package in.gov.jci.hrms.entity;

public enum PostMovementRequestStatus {
    DRAFT,
    SUBMITTED,
    APPROVED,
    REJECTED,
    WITHDRAWN,
    EFFECTIVE,
    CANCELLED;

    public boolean isTerminal() {
        return this == REJECTED || this == WITHDRAWN || this == EFFECTIVE || this == CANCELLED;
    }

    public boolean isActive() {
        return this == DRAFT || this == SUBMITTED || this == APPROVED;
    }
}
