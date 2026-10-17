package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.EligibilityReasonCode;

import java.time.LocalDate;
import java.util.List;

/**
 * Read-only promotion eligibility preview for one employee.
 * Never creates a promotion transaction or reserves a vacancy.
 */
public record EmployeeEligibilityResponse(
        Long employeeId,
        String employeeCode,
        LocalDate asOf,
        Long substantivePostId,
        Long feederGroupId,
        String feederGroupCode,
        Long feederScaleId,
        String feederScaleCode,
        Long targetGroupId,
        String targetGroupCode,
        Long matchedRuleSetId,
        String matchedRuleSetCode,
        boolean eligible,
        List<EligibilityReasonCode> reasons
) {}
