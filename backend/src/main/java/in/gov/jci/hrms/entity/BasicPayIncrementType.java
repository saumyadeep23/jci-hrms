package in.gov.jci.hrms.entity;

/** How an employee's effective date for a given batch's increment was determined. */
public enum BasicPayIncrementType {
    /** Present on the increment month's 1st - effective that day. */
    REGULAR,
    /** Absent on the 1st; effective the date attendance shows they reported back within the same month. */
    HELD
}
