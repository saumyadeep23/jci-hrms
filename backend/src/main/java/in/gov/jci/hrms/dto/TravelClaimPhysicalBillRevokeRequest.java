package in.gov.jci.hrms.dto;

/** TA4 checker action: {@code reason} is mandatory. */
public record TravelClaimPhysicalBillRevokeRequest(
        String reason
) {}
