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
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Maker-checker change request covering tada_journey_entitlement (JOURNEY_ENTITLEMENT) edits.
 * DRAFT is a persisted, editable row owned by its maker; SUBMITTED/VERIFIED/PUBLISHED/REJECTED
 * follow TadaClaimService's own Draft->Submit->Verify->Approve convention for this same TA/DA
 * domain. The proposed change is only ever executed at PUBLISHED time (see
 * TadaMasterGovernanceService) - nothing here mutates tada_journey_entitlement before then.
 *
 * <p>{@code TadaChangeTargetType.RATE} is retained as an enum value (target_type's DB CHECK
 * constraint still allows it) but no longer creatable - tada_rate_master governance was retired
 * since that table is blank/unused. This entity no longer carries a targetRate association; the
 * target_rate_id column (added by V207) is left unmapped rather than dropped, consistent with
 * leaving tada_rate_master's own schema untouched.
 */
@Entity
@Table(name = "tada_master_change_requests")
public class TadaMasterChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, length = 40, unique = true)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 20)
    private TadaChangeTargetType targetType;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 10)
    private TadaChangeAction action;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_entitlement_id")
    private TadaJourneyEntitlement targetEntitlement;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposed_payload", nullable = false)
    private String proposedPayload;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "justification", nullable = false, columnDefinition = "TEXT")
    private String justification;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TadaMasterChangeStatus status = TadaMasterChangeStatus.DRAFT;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "submitted_by")
    private Long submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "verified_by")
    private Long verifiedBy;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "verify_remarks", columnDefinition = "TEXT")
    private String verifyRemarks;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_remarks", columnDefinition = "TEXT")
    private String decisionRemarks;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TadaMasterChangeRequest() {
    }

    public TadaMasterChangeRequest(String requestNumber, TadaChangeTargetType targetType, TadaChangeAction action,
                                    String proposedPayload, LocalDate effectiveFrom, String justification, Long createdBy) {
        this.requestNumber = requestNumber;
        this.targetType = targetType;
        this.action = action;
        this.proposedPayload = proposedPayload;
        this.effectiveFrom = effectiveFrom;
        this.justification = justification;
        this.createdBy = createdBy;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public TadaChangeTargetType getTargetType() { return targetType; }
    public TadaChangeAction getAction() { return action; }
    public TadaJourneyEntitlement getTargetEntitlement() { return targetEntitlement; }
    public void setTargetEntitlement(TadaJourneyEntitlement targetEntitlement) { this.targetEntitlement = targetEntitlement; }
    public String getProposedPayload() { return proposedPayload; }
    public void setProposedPayload(String proposedPayload) { this.proposedPayload = proposedPayload; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public String getJustification() { return justification; }
    public void setJustification(String justification) { this.justification = justification; }
    public TadaMasterChangeStatus getStatus() { return status; }
    public void setStatus(TadaMasterChangeStatus status) { this.status = status; }
    public Long getCreatedBy() { return createdBy; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public Long getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(Long verifiedBy) { this.verifiedBy = verifiedBy; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public String getVerifyRemarks() { return verifyRemarks; }
    public void setVerifyRemarks(String verifyRemarks) { this.verifyRemarks = verifyRemarks; }
    public Long getDecidedBy() { return decidedBy; }
    public void setDecidedBy(Long decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getDecisionRemarks() { return decisionRemarks; }
    public void setDecisionRemarks(String decisionRemarks) { this.decisionRemarks = decisionRemarks; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
