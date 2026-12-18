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
        Instant actedAt,
        String actorFullName,
        String actorDesignation
) {
    public TravelClaimActionHistoryEntry(Long id, String actionType, Long actorEmployeeId, String actorEmployeeCode,
            String fromStatus, String toStatus, String actionReason, String supplementaryData, Instant actedAt) {
        this(id, actionType, actorEmployeeId, actorEmployeeCode, fromStatus, toStatus, actionReason, supplementaryData,
                actedAt, null, null);
    }
}
