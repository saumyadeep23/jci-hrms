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

/**
 * Fail-isolated notification outbox for POST-04 reconciliation events.
 *
 * <p>Written inside the approval transaction so the notification is durable,
 * but fan-out to configured Functional Director recipients is handled
 * asynchronously. Failure to fan-out (processed_at stays null) does NOT roll
 * back the approval — retry_count and last_error enable diagnostics and replay.
 */
@Entity
@Table(name = "post_reconciliation_outbox")
public class PostReconciliationOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private PostReconciliationRequest request;

    @Column(name = "event_type", nullable = false, length = 50)
    private String eventType;

    @Column(name = "recipient_code", length = 100)
    private String recipientCode;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    protected PostReconciliationOutbox() {
    }

    public PostReconciliationOutbox(PostReconciliationRequest request, String eventType,
                                     String recipientCode, String payloadJson) {
        this.request = request;
        this.eventType = eventType;
        this.recipientCode = recipientCode;
        this.payloadJson = payloadJson;
    }

    public Long getId() { return id; }
    public PostReconciliationRequest getRequest() { return request; }
    public String getEventType() { return eventType; }
    public String getRecipientCode() { return recipientCode; }
    public String getPayloadJson() { return payloadJson; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getProcessedAt() { return processedAt; }
    public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
    public int getRetryCount() { return retryCount; }
    public void setRetryCount(int retryCount) { this.retryCount = retryCount; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
}
