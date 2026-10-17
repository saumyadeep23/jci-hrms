package in.gov.jci.hrms.dto;

/** TA4 maker action: {@code decision} must be {@code RECEIVED} or {@code NOT_RECEIVED}. */
public record TravelClaimPhysicalBillReceiptRequest(
        String decision,
        String remarks
) {}
