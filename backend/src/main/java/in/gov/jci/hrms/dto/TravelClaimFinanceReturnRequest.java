package in.gov.jci.hrms.dto;

/** TA5: return an examined claim to HR. A reason is mandatory - validated in the service, not just here. */
public record TravelClaimFinanceReturnRequest(String reason) {}
