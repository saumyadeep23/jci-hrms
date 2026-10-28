package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * APPEND-ONLY - one row per reconciliation event, never updated or deleted, even a duplicate, late,
 * or conflicting one (bank evidence is never discarded). {@code evidenceReference} is mandatory for
 * SUCCESS/FAILURE (enforced at the DB level by {@code chk_outcome_evidence}, V273) - a bare operator
 * claim can never finalize a payment outcome. Kept separate from {@link RemittanceItemAttempt} (which
 * is immutable in a different sense - the submission instruction itself) precisely so multiple
 * outcome events can exist per attempt without ever mutating one row in place.
 */
@Entity
@Table(name = "remittance_item_attempt_outcomes")
public class RemittanceItemAttemptOutcome {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_id", nullable = false, updatable = false)
    private Long attemptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = 10)
    private RemittanceOutcome outcome;

    @Column(name = "bank_reference_confirmed", updatable = false, length = 120)
    private String bankReferenceConfirmed;

    @Column(name = "evidence_reference", updatable = false, length = 200)
    private String evidenceReference;

    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recorded_by", updatable = false)
    private Employee recordedBy;

    @Column(name = "recorded_at", insertable = false, updatable = false)
    private Instant recordedAt;

    protected RemittanceItemAttemptOutcome() {
    }

    public RemittanceItemAttemptOutcome(Long attemptId, RemittanceOutcome outcome, String bankReferenceConfirmed,
                                         String evidenceReference, String reason, Employee recordedBy) {
        this.attemptId = attemptId;
        this.outcome = outcome;
        this.bankReferenceConfirmed = bankReferenceConfirmed;
        this.evidenceReference = evidenceReference;
        this.reason = reason;
        this.recordedBy = recordedBy;
    }

    public Long getId() { return id; }
    public Long getAttemptId() { return attemptId; }
    public RemittanceOutcome getOutcome() { return outcome; }
    public String getBankReferenceConfirmed() { return bankReferenceConfirmed; }
    public String getEvidenceReference() { return evidenceReference; }
    public String getReason() { return reason; }
    public Employee getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
}
