package in.gov.jci.hrms.dto;

/** Request body for approve / reject / return actions on an R&P rule set request. */
public record RpApprovalDto(Long expectedVersion, String remarks) {}
