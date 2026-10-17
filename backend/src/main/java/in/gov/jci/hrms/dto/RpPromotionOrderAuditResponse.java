package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.RpPromotionOrderAudit; import java.time.Instant; import java.util.UUID;
/** Stable, read-only timeline representation; ordering is audit identity ascending. */
public record RpPromotionOrderAuditResponse(Long id,String actionCode,String actor,String actorRole,UUID caseId,String idempotencyKey,String correlationId,String detailsJson,Instant occurredAt){ public static RpPromotionOrderAuditResponse from(RpPromotionOrderAudit a){return new RpPromotionOrderAuditResponse(a.getId(),a.getActionCode(),a.getActor(),a.getActorRole(),a.getCaseId(),a.getIdempotencyKey(),a.getCorrelationId(),a.getDetailsJson(),a.getCreatedAt());} }
