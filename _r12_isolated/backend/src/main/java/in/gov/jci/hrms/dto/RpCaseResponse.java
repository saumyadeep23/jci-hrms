package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.RpCase;
import java.time.Instant;
import java.util.UUID;
public record RpCaseResponse(UUID id, String caseNumber, String caseType, String status,
                             Instant cutOffDate, Instant validUntil, String createdBy, String approvedBy) {
    public static RpCaseResponse from(RpCase c) { return new RpCaseResponse(c.getId(), c.getCaseNumber(), c.getCaseType().name(), c.getCaseStatus().name(), c.getCutOffDate(), c.getValidUntil(), c.getCreatedBy(), c.getApprovedBy()); }
}
