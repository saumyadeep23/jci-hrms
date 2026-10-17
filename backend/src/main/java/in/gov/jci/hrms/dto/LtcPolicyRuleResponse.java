package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcRuleStatus;
import in.gov.jci.hrms.entity.LtcRuleType;

import java.time.Instant;
import java.time.LocalDate;

public record LtcPolicyRuleResponse(
        Long id,
        String ruleCode,
        LtcRuleType ruleType,
        Long authorityId,
        String authorityIdentifier,
        String title,
        int version,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        LtcRuleStatus status,
        String employmentCategory,
        boolean authorityConfirmed,
        boolean jciApplicabilityConfirmed,
        String parameters,
        String humanDescription,
        String sourceClause,
        Instant createdAt
) {}
