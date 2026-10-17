package in.gov.jci.hrms.entity;

public enum LtcEntitlementStatus {
    AVAILABLE,
    RESERVED,
    CONSUMED,
    EXPIRED,
    /** Administratively disabled by authorised HR (LTC_ENTITLEMENT_MANAGE); row and history retained. */
    UNAVAILABLE
}
