package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * IMMUTABLE submission instruction - one row per bank-submission try, created once and never
 * updated. {@link #finalizedOutcomeId} is write-once (set by the FIRST SUCCESS/FAILURE outcome event
 * recorded against this attempt) and is what makes finalization idempotent - see
 * RemittanceItemAttemptOutcome's own javadoc for why outcome events themselves stay append-only
 * rather than living on this row.
 */
@Entity
@Table(name = "remittance_item_attempts")
public class RemittanceItemAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false, updatable = false)
    private Long itemId;

    @Column(name = "instruction_revision_id", nullable = false, updatable = false)
    private Long instructionRevisionId;

    @Column(name = "attempt_no", nullable = false, updatable = false)
    private int attemptNo;

    @Column(name = "submitted_at", insertable = false, updatable = false)
    private Instant submittedAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submitted_by", updatable = false)
    private Employee submittedBy;

    @Column(name = "bank_reference_requested", updatable = false, length = 120)
    private String bankReferenceRequested;

    @Column(name = "finalized_outcome_id")
    private Long finalizedOutcomeId;

    protected RemittanceItemAttempt() {
    }

    public RemittanceItemAttempt(Long itemId, Long instructionRevisionId, int attemptNo, Employee submittedBy, String bankReferenceRequested) {
        this.itemId = itemId;
        this.instructionRevisionId = instructionRevisionId;
        this.attemptNo = attemptNo;
        this.submittedBy = submittedBy;
        this.bankReferenceRequested = bankReferenceRequested;
    }

    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public Long getInstructionRevisionId() { return instructionRevisionId; }
    public int getAttemptNo() { return attemptNo; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Employee getSubmittedBy() { return submittedBy; }
    public String getBankReferenceRequested() { return bankReferenceRequested; }
    public Long getFinalizedOutcomeId() { return finalizedOutcomeId; }

    /** Write-once: callers must have already verified this is null before calling, under the item's row lock. */
    public void finalizeWith(Long outcomeId) {
        this.finalizedOutcomeId = outcomeId;
    }
}
