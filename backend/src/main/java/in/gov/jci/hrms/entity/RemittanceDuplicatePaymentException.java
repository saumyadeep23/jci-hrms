package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One row per detected late/conflicting-outcome conflict (e.g. a late SUCCESS against an attempt
 * whose item is already finalized FAILED, or already PAID via a different attempt). Freezes the
 * WHOLE liability ({@code sourceType}/{@code sourceId}, V275) - every item ever created for it,
 * including one belonging to a released-and-later-recreated allocation, has {@code
 * RemittanceItem.underInvestigation} set, and no new allocation for this liability may be created -
 * no retry, no resubmission, no new attempt, no posting, no fresh pickup - until an operator resolves
 * it here with mandatory evidence. {@code itemId} is kept as the specific item the conflict was first
 * detected against, for display; the liability-wide freeze is enforced via {@code sourceType}/{@code
 * sourceId}, not {@code itemId} alone. The system never auto-resolves or auto-reverses money because
 * of one of these.
 */
@Entity
@Table(name = "remittance_duplicate_payment_exceptions")
public class RemittanceDuplicatePaymentException {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false, updatable = false)
    private Long itemId;

    @Column(name = "source_type", nullable = false, updatable = false, length = 40)
    private String sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @Column(name = "triggering_attempt_id", nullable = false, updatable = false)
    private Long triggeringAttemptId;

    @Column(name = "triggering_outcome_id", nullable = false, updatable = false)
    private Long triggeringOutcomeId;

    @Column(name = "detected_at", insertable = false, updatable = false)
    private Instant detectedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RemittanceExceptionStatus status = RemittanceExceptionStatus.OPEN;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private Employee resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolution_evidence", columnDefinition = "TEXT")
    private String resolutionEvidence;

    protected RemittanceDuplicatePaymentException() {
    }

    public RemittanceDuplicatePaymentException(Long itemId, String sourceType, Long sourceId, Long triggeringAttemptId, Long triggeringOutcomeId) {
        this.itemId = itemId;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.triggeringAttemptId = triggeringAttemptId;
        this.triggeringOutcomeId = triggeringOutcomeId;
    }

    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public String getSourceType() { return sourceType; }
    public Long getSourceId() { return sourceId; }
    public Long getTriggeringAttemptId() { return triggeringAttemptId; }
    public Instant getDetectedAt() { return detectedAt; }
    public Long getTriggeringOutcomeId() { return triggeringOutcomeId; }
    public RemittanceExceptionStatus getStatus() { return status; }
    public Employee getResolvedBy() { return resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public String getResolutionEvidence() { return resolutionEvidence; }

    public void resolve(RemittanceExceptionStatus resolution, Employee by, String evidence) {
        this.status = resolution;
        this.resolvedBy = by;
        this.resolvedAt = Instant.now();
        this.resolutionEvidence = evidence;
    }
}
