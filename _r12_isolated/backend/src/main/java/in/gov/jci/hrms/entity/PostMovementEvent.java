package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/** POST-07 outbox event for downstream integration (POST-08 authority routing, POST-09 payroll/leave). */
@Entity
@Table(name = "post_movement_events")
public class PostMovementEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private PostMovementRequest request;

    @Column(name = "event_type", nullable = false, length = 20)
    private String eventType;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "source_post_id")
    private Long sourcePostId;

    @Column(name = "dest_post_id")
    private Long destPostId;

    @Column(name = "effective_date")
    private LocalDate effectiveDate;

    @Column(name = "actor", nullable = false, length = 100)
    private String actor;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "last_error")
    private String lastError;

    protected PostMovementEvent() {
    }

    public PostMovementEvent(PostMovementRequest request, String eventType, Long employeeId,
                              Long sourcePostId, Long destPostId, LocalDate effectiveDate, String actor,
                              String payloadJson) {
        this.request = request;
        this.eventType = eventType;
        this.employeeId = employeeId;
        this.sourcePostId = sourcePostId;
        this.destPostId = destPostId;
        this.effectiveDate = effectiveDate;
        this.actor = actor;
        this.payloadJson = payloadJson;
    }

    public Long getId() { return id; }
    public PostMovementRequest getRequest() { return request; }
    public String getEventType() { return eventType; }
    public Long getEmployeeId() { return employeeId; }
    public Long getSourcePostId() { return sourcePostId; }
    public Long getDestPostId() { return destPostId; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public String getActor() { return actor; }
    public String getPayloadJson() { return payloadJson; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getProcessedAt() { return processedAt; }
    public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
    public int getRetryCount() { return retryCount; }
    public String getLastError() { return lastError; }
}
