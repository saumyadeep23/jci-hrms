package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcAuthorityType;

import java.time.Instant;
import java.time.LocalDate;

public record LtcPolicyAuthorityResponse(
        Long id,
        LtcAuthorityType authorityType,
        String identifier,
        String title,
        LocalDate issueDate,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        LtcAuthorityStatus status,
        String applicability,
        Long supersedesId,
        String sourceDocument,
        String notes,
        int version,
        Instant createdAt
) {}
