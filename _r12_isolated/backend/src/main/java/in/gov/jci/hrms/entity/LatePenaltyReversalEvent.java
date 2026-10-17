package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** Append-only audit trail of the late-attendance penalty reversal workflow (no update / delete - enforced by trigger in V114). */
@Entity
@Table(name = "late_penalty_reversal_events")
public class LatePenaltyReversalEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "request_id", nullable = false, updatable = false) private Long requestId;
    @Column(name = "event_type", nullable = false, length = 30, updatable = false) private String eventType;
    @Column(name = "actor_employee_id", updatable = false) private Long actorEmployeeId;
    @Column(name = "detail", length = 1000, updatable = false) private String detail;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected LatePenaltyReversalEvent() { }

    public LatePenaltyReversalEvent(Long requestId, String eventType, Long actorEmployeeId, String detail) {
        this.requestId = requestId; this.eventType = eventType; this.actorEmployeeId = actorEmployeeId;
        this.detail = detail != null && detail.length() > 1000 ? detail.substring(0, 1000) : detail;
    }

    public Long getId() { return id; }
    public Long getRequestId() { return requestId; }
    public String getEventType() { return eventType; }
    public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getDetail() { return detail; }
    public Instant getCreatedAt() { return createdAt; }
}
