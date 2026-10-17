package in.gov.jci.hrms.dto;

/** TA5: add a Finance examination note - never changes the claim's own workflow status. */
public record TravelClaimFinanceExaminationRequest(String note) {}
