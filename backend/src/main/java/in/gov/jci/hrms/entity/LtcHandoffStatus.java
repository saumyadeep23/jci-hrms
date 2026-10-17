package in.gov.jci.hrms.entity;

/** Shared handoff lifecycle states for Service Book and TA/DA handoffs. */
public enum LtcHandoffStatus {
    PENDING,
    SENT,
    ACKNOWLEDGED,
    DONE,
    FAILED
}
