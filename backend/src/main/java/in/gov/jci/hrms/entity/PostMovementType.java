package in.gov.jci.hrms.entity;

public enum PostMovementType {
    JOINING_POSTING,
    TRANSFER,
    PROMOTION,
    RELEASE,
    ADDITIONAL_CHARGE,
    ACTING,
    LOOK_AFTER;

    public boolean isSubstantive() {
        return this == JOINING_POSTING || this == TRANSFER || this == PROMOTION || this == RELEASE;
    }

    public boolean requiresDestination() {
        return this == JOINING_POSTING || this == TRANSFER || this == PROMOTION
                || this == ADDITIONAL_CHARGE || this == ACTING || this == LOOK_AFTER;
    }

    public boolean requiresSource() {
        return this == TRANSFER || this == RELEASE || this == PROMOTION;
    }
}
