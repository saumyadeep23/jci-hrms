package in.gov.jci.hrms.dto;

import java.time.Instant;

public record TravelClaimActionHistoryEntry(
        Long id,
        String actionType,
        Long actorEmployeeId,
        String actorEmployeeCode,
        String fromStatus,
        String toStatus,
        String actionReason,
        String supplementaryData,
        Instant actedAt
) {}
