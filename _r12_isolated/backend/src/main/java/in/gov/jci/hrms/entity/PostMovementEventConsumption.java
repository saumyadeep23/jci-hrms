package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;

/** POST-09's per-consumer idempotency ledger; deliberately separate from V145 outbox fields. */
@Entity
@Table(name = "post_movement_event_consumptions")
public class PostMovementEventConsumption {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "movement_event_id", nullable = false)
    private PostMovementEvent movementEvent;
    @Column(name = "consumer_code", nullable = false, length = 50) private String consumerCode;
    @Column(name = "idempotency_key", nullable = false, length = 160) private String idempotencyKey;
    @Column(nullable = false, length = 20) private String status = "PENDING";
    @Column(name = "attempt_count", nullable = false) private int attemptCount;
    @Column(name = "last_error") private String lastError;
    @Column(name = "processed_at") private Instant processedAt;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    protected PostMovementEventConsumption() {}
    public PostMovementEventConsumption(PostMovementEvent event, String consumerCode) {
        this.movementEvent = event; this.consumerCode = consumerCode;
        this.idempotencyKey = consumerCode + ":event:" + event.getId();
    }
    public void markProcessed() { attemptCount++; status = "PROCESSED"; lastError = null; processedAt = Instant.now(); }
    public void markFailed(Exception error) { attemptCount++; status = "FAILED"; lastError = error.getMessage(); }
    public Long getId() { return id; }
    public PostMovementEvent getMovementEvent() { return movementEvent; }
    public String getConsumerCode() { return consumerCode; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public String getLastError() { return lastError; }
    public Instant getProcessedAt() { return processedAt; }
}
