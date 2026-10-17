package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** Append-only audit trail of a Link Officer assignment lifecycle (DB trigger forbids UPDATE/DELETE). */
@Entity @Table(name = "leave_link_officer_events")
public class LeaveLinkOfficerEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "assignment_id", nullable = false, updatable = false) private Long assignmentId;
    @Column(name = "event_type", nullable = false, updatable = false) private String eventType;
    @Column(name = "actor_employee_id", updatable = false) private Long actorEmployeeId;
    @Column(updatable = false) private String detail;
    @Column(name = "created_at", insertable = false, updatable = false) private Instant createdAt;
    protected LeaveLinkOfficerEvent() {}
    public LeaveLinkOfficerEvent(Long assignmentId, String eventType, Long actorEmployeeId, String detail) { this.assignmentId = assignmentId; this.eventType = eventType; this.actorEmployeeId = actorEmployeeId; this.detail = detail; }
    public Long getId() { return id; } public Long getAssignmentId() { return assignmentId; } public String getEventType() { return eventType; } public Long getActorEmployeeId() { return actorEmployeeId; }
    public String getDetail() { return detail; } public Instant getCreatedAt() { return createdAt; }
}
