package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Append-only Release 09 timeline record. No setters are intentionally exposed. */
@Entity @Table(name = "rp_promotion_order_audit")
public class RpPromotionOrderAudit {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "order_id", nullable = false) private RpPromotionOrder order;
 @Column(name="action_code",nullable=false) private String actionCode; @Column(nullable=false) private String actor;
 @Column(name="actor_role") private String actorRole; @Column(name="idempotency_key") private String idempotencyKey;
 @Column(name="case_id") private java.util.UUID caseId; @Column(name="correlation_id") private String correlationId;
 @JdbcTypeCode(SqlTypes.JSON) @Column(name="details_json",nullable=false,columnDefinition="jsonb") private String detailsJson="{}";
 @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt=Instant.now();
 protected RpPromotionOrderAudit() { }
 public RpPromotionOrderAudit(RpPromotionOrder order,String action,String actor,String correlation) { this.order=order;actionCode=action;this.actor=actor;actorRole="DATABASE_RBAC";idempotencyKey=order.getIdempotencyKey();caseId=order.getPanelEntry().getPanel().getCaseRecord().getId();correlationId=correlation; }
 public RpPromotionOrderAudit(RpPromotionOrder order,String action,String actor,String role,String correlation) { this(order,action,actor,correlation);actorRole=role; }
 public RpPromotionOrderAudit(RpPromotionOrder order,String action,String actor,String role,String correlation,String details) { this(order,action,actor,role,correlation);detailsJson=details==null||details.isBlank()?"{}":details; }
 public Long getId(){return id;} public String getActionCode(){return actionCode;} public String getActor(){return actor;} public String getActorRole(){return actorRole;} public String getIdempotencyKey(){return idempotencyKey;} public java.util.UUID getCaseId(){return caseId;} public String getCorrelationId(){return correlationId;} public String getDetailsJson(){return detailsJson;} public Instant getCreatedAt(){return createdAt;}
}
