package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.SeniorityRegisterAudit;
import java.time.Instant;
import java.util.UUID;

public record SeniorityAuditResponse(Long id, String action, String actor, String actorRole, Instant occurredAt, String remarks) {
    public static SeniorityAuditResponse from(SeniorityRegisterAudit a) {
        return new SeniorityAuditResponse(a.getId(), a.getAction(), a.getActor(), a.getActorRole(), a.getOccurredAt(), null);
    }
}
