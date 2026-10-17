package in.gov.jci.hrms.dto;

/** TA4 checker action: optional forwarding remarks (e.g. a Finance routing note). */
public record TravelClaimPhysicalBillForwardRequest(
        String remarks
) {}
