package in.gov.jci.hrms.dto;

import java.util.List;

/** Employee Eligibility tab: one dependent's Family Register particulars plus their existing CEA/Hostel Subsidy claims for the requested academic year. */
public record CeaEligibilityItemResponse(
        DependentResponse dependent,
        String academicYear,
        List<CeaClaimResponse> claimsForAcademicYear
) {
}
