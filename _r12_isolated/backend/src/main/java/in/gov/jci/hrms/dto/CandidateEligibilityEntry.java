package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.EligibilityReasonCode;

import java.util.List;

/**
 * One row of the eligible-candidate diagnostic list.
 * Read-only — does not create a promotion.
 */
public record CandidateEligibilityEntry(
        Long employeeId,
        String employeeCode,
        String employeeName,
        boolean eligible,
        List<EligibilityReasonCode> reasons
) {}
