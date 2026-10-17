package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.RpZoneCandidate;
import java.util.Map;
import java.util.UUID;

/** Read model for an immutable candidate-zone fact captured for an R&P case. */
public record RpZoneCandidateDTO(Long candidateSnapshotId, UUID caseId, Long employeeId,
                                 Integer seniorityRank, String zoneStatus,
                                 Map<String, Object> snapshotJson) {
    public static RpZoneCandidateDTO from(RpZoneCandidate row) {
        return new RpZoneCandidateDTO(row.getId(), row.getCaseId(), row.getEmployeeId(),
                row.getSeniorityRank(), row.getEligibilityStatus(), row.getSnapshotJson());
    }
}
