package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** Append-only audit event of the monthly late-attendance condonation workflow (no update / delete - trigger in V115). */
@Entity
@Table(name = "late_condonation_events")
public class LateCondonationEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "cycle_id", nullable = false, updatable = false) private Long cycleId;
    @Column(name = "batch_id", updatable = false) private Long batchId;
    @Column(name = "record_id", updatable = false) private Long recordId;
    @Column(name = "event_type", nullable = false, length = 40, updatable = false) private String eventType;
    @Column(name = "actor_employee_id", updatable = false) private Long actorEmployeeId;
    @Column(name = "old_state", length = 40, updatable = false) private String oldState;
    @Column(name = "new_state", length = 40, updatable = false) private String newState;
    @Column(name = "detail", length = 1000, updatable = false) private String detail;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected LateCondonationEvent() { }
    public LateCondonationEvent(Long cycleId, Long batchId, Long recordId, String type, Long actor, String oldState, String newState, String detail) {
        this.cycleId = cycleId; this.batchId = batchId; this.recordId = recordId; this.eventType = type; this.actorEmployeeId = actor; this.oldState = oldState; this.newState = newState;
        this.detail = detail != null && detail.length() > 1000 ? detail.substring(0, 1000) : detail;
    }
    public Long getId() { return id; }
    public Long getCycleId() { return cycleId; }
    public Long getRecordId() { return recordId; }
    public String getEventType() { return eventType; }
    public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getOldState() { return oldState; }
    public String getNewState() { return newState; }
    public String getDetail() { return detail; }
    public Instant getCreatedAt() { return createdAt; }
}
