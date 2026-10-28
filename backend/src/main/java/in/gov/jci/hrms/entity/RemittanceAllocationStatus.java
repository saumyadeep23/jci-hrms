package in.gov.jci.hrms.entity;

/** RESERVED is the only live state; RELEASED is terminal - a released allocation is never reused, see RemittanceAllocation's own javadoc. */
public enum RemittanceAllocationStatus {
    RESERVED,
    RELEASED
}
