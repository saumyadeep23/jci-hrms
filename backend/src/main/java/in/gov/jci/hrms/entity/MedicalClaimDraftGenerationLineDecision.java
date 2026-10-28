package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * MED-12A: the employee's mutable, re-decidable review outcome for one immutable
 * {@link MedicalClaimDraftGenerationLine} - kept separate from that immutable evidence row on
 * purpose (MED-12 plan §4: "keep completed generation evidence immutable; record
 * application/review events separately"). Re-decidable (upsert by {@code generationLine}) until
 * the claim is submitted.
 */
@Entity
@Table(name = "medical_claim_draft_generation_line_decisions")
public class MedicalClaimDraftGenerationLineDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "generation_line_id", nullable = false, unique = true)
    private MedicalClaimDraftGenerationLine generationLine;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 30)
    private MedicalClaimDraftGenerationLineDecisionType decision;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 20)
    private MedicalRateCategory category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "decided_by_employee_id", nullable = false)
    private Employee decidedBy;

    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt;

    @Column(name = "review_confirmed", nullable = false)
    private boolean reviewConfirmed;

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resulting_bill_line_id")
    private MedicalClaimBillLine resultingBillLine;

    protected MedicalClaimDraftGenerationLineDecision() {
    }

    public MedicalClaimDraftGenerationLineDecision(MedicalClaimDraftGenerationLine generationLine,
            MedicalClaimDraftGenerationLineDecisionType decision, MedicalRateCategory category, Employee decidedBy,
            Instant decidedAt, boolean reviewConfirmed, String resolutionNote,
            MedicalClaimBillLine resultingBillLine) {
        this.generationLine = generationLine;
        this.decision = decision;
        this.category = category;
        this.decidedBy = decidedBy;
        this.decidedAt = decidedAt;
        this.reviewConfirmed = reviewConfirmed;
        this.resolutionNote = resolutionNote;
        this.resultingBillLine = resultingBillLine;
    }

    public void update(MedicalClaimDraftGenerationLineDecisionType decision, MedicalRateCategory category,
                        Employee decidedBy, Instant decidedAt, boolean reviewConfirmed, String resolutionNote,
                        MedicalClaimBillLine resultingBillLine) {
        this.decision = decision;
        this.category = category;
        this.decidedBy = decidedBy;
        this.decidedAt = decidedAt;
        this.reviewConfirmed = reviewConfirmed;
        this.resolutionNote = resolutionNote;
        this.resultingBillLine = resultingBillLine;
    }

    public Long getId() { return id; }
    public MedicalClaimDraftGenerationLine getGenerationLine() { return generationLine; }
    public MedicalClaimDraftGenerationLineDecisionType getDecision() { return decision; }
    public MedicalRateCategory getCategory() { return category; }
    public Employee getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public boolean isReviewConfirmed() { return reviewConfirmed; }
    public String getResolutionNote() { return resolutionNote; }
    public MedicalClaimBillLine getResultingBillLine() { return resultingBillLine; }
}
