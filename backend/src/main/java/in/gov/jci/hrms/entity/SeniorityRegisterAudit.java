package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "seniority_register_audit")
public class SeniorityRegisterAudit {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "register_id", nullable = false) private Long registerId;
    @Column(name = "version_id") private UUID versionId;
    @Column(name = "action", nullable = false, length = 60) private String action;
    @Column(name = "actor", nullable = false, length = 100) private String actor;
    @Column(name = "actor_role", nullable = false, length = 80) private String actorRole;
    @Column(name = "occurred_at", nullable = false) private Instant occurredAt = Instant.now();
    @Column(name = "before_snapshot", nullable = false, columnDefinition = "TEXT") private String beforeSnapshot = "{}";
    @Column(name = "after_snapshot", nullable = false, columnDefinition = "TEXT") private String afterSnapshot = "{}";
    @Column(name = "remarks", columnDefinition = "TEXT") private String remarks;
    @Column(name = "order_reference", length = 300) private String orderReference;

    protected SeniorityRegisterAudit() {}

    public SeniorityRegisterAudit(Long registerId, UUID versionId, String action,
                                   String actor, String actorRole,
                                   String beforeSnapshot, String afterSnapshot,
                                   String remarks, String orderReference) {
        this.registerId = registerId; this.versionId = versionId; this.action = action;
        this.actor = actor; this.actorRole = actorRole;
        if (beforeSnapshot != null) this.beforeSnapshot = beforeSnapshot;
        if (afterSnapshot != null) this.afterSnapshot = afterSnapshot;
        this.remarks = remarks; this.orderReference = orderReference;
    }

    public Long getId() { return id; }
    public Long getRegisterId() { return registerId; }
    public UUID getVersionId() { return versionId; }
    public String getAction() { return action; }
    public String getActor() { return actor; }
    public String getActorRole() { return actorRole; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getBeforeSnapshot() { return beforeSnapshot; }
    public String getAfterSnapshot() { return afterSnapshot; }
}
