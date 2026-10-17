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
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * POST-04 reconciliation change request lifecycle entity.
 *
 * <p>Lifecycle: DRAFT → SUBMITTED → HOLD_APPROVED → CLEARANCE_SUBMITTED → CLEARED
 *                                  ↘ HOLD_REJECTED
 *              DRAFT/SUBMITTED → WITHDRAWN
 *
 * <p>submitted_by / hold_reviewed_by / clearance_reviewed_by store the JWT
 * subject (username) so the audit trail survives account deactivation and
 * no-self-approval checks work without resolving an Employee row.
 */
@Entity
@Table(name = "post_reconciliation_requests")
public class PostReconciliationRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_post_id", nullable = false)
    private PostMaster targetPost;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReconciliationRequestStatus status = ReconciliationRequestStatus.DRAFT;

    @Column(name = "discrepancy_summary", columnDefinition = "TEXT")
    private String discrepancySummary;

    @Column(name = "source_doc_refs", columnDefinition = "TEXT")
    private String sourceDocRefs;

    @Column(name = "requested_effective_date")
    private LocalDate requestedEffectiveDate;

    @Column(name = "freeze_reason", nullable = false, length = 50)
    private String freezeReason = "UNDER_AUDIT_REVIEW";

    @Column(name = "clearance_reference", length = 200)
    private String clearanceReference;

    @Column(name = "clearance_order_date")
    private LocalDate clearanceOrderDate;

    @Column(name = "approved_correction_details", columnDefinition = "TEXT")
    private String approvedCorrectionDetails;

    @Column(name = "submitted_by", length = 100)
    private String submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "hold_reviewed_by", length = 100)
    private String holdReviewedBy;

    @Column(name = "hold_reviewed_at")
    private Instant holdReviewedAt;

    @Column(name = "hold_review_remarks", columnDefinition = "TEXT")
    private String holdReviewRemarks;

    @Column(name = "clearance_submitted_by", length = 100)
    private String clearanceSubmittedBy;

    @Column(name = "clearance_submitted_at")
    private Instant clearanceSubmittedAt;

    @Column(name = "clearance_reviewed_by", length = 100)
    private String clearanceReviewedBy;

    @Column(name = "clearance_reviewed_at")
    private Instant clearanceReviewedAt;

    @Column(name = "clearance_review_remarks", columnDefinition = "TEXT")
    private String clearanceReviewRemarks;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PostReconciliationRequest() {
    }

    public PostReconciliationRequest(String requestNumber, PostMaster targetPost) {
        this.requestNumber = requestNumber;
        this.targetPost = targetPost;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public PostMaster getTargetPost() { return targetPost; }
    public ReconciliationRequestStatus getStatus() { return status; }
    public void setStatus(ReconciliationRequestStatus status) { this.status = status; }
    public String getDiscrepancySummary() { return discrepancySummary; }
    public void setDiscrepancySummary(String discrepancySummary) { this.discrepancySummary = discrepancySummary; }
    public String getSourceDocRefs() { return sourceDocRefs; }
    public void setSourceDocRefs(String sourceDocRefs) { this.sourceDocRefs = sourceDocRefs; }
    public LocalDate getRequestedEffectiveDate() { return requestedEffectiveDate; }
    public void setRequestedEffectiveDate(LocalDate requestedEffectiveDate) { this.requestedEffectiveDate = requestedEffectiveDate; }
    public String getFreezeReason() { return freezeReason; }
    public String getClearanceReference() { return clearanceReference; }
    public void setClearanceReference(String clearanceReference) { this.clearanceReference = clearanceReference; }
    public LocalDate getClearanceOrderDate() { return clearanceOrderDate; }
    public void setClearanceOrderDate(LocalDate clearanceOrderDate) { this.clearanceOrderDate = clearanceOrderDate; }
    public String getApprovedCorrectionDetails() { return approvedCorrectionDetails; }
    public void setApprovedCorrectionDetails(String approvedCorrectionDetails) { this.approvedCorrectionDetails = approvedCorrectionDetails; }
    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public String getHoldReviewedBy() { return holdReviewedBy; }
    public void setHoldReviewedBy(String holdReviewedBy) { this.holdReviewedBy = holdReviewedBy; }
    public Instant getHoldReviewedAt() { return holdReviewedAt; }
    public void setHoldReviewedAt(Instant holdReviewedAt) { this.holdReviewedAt = holdReviewedAt; }
    public String getHoldReviewRemarks() { return holdReviewRemarks; }
    public void setHoldReviewRemarks(String holdReviewRemarks) { this.holdReviewRemarks = holdReviewRemarks; }
    public String getClearanceSubmittedBy() { return clearanceSubmittedBy; }
    public void setClearanceSubmittedBy(String clearanceSubmittedBy) { this.clearanceSubmittedBy = clearanceSubmittedBy; }
    public Instant getClearanceSubmittedAt() { return clearanceSubmittedAt; }
    public void setClearanceSubmittedAt(Instant clearanceSubmittedAt) { this.clearanceSubmittedAt = clearanceSubmittedAt; }
    public String getClearanceReviewedBy() { return clearanceReviewedBy; }
    public void setClearanceReviewedBy(String clearanceReviewedBy) { this.clearanceReviewedBy = clearanceReviewedBy; }
    public Instant getClearanceReviewedAt() { return clearanceReviewedAt; }
    public void setClearanceReviewedAt(Instant clearanceReviewedAt) { this.clearanceReviewedAt = clearanceReviewedAt; }
    public String getClearanceReviewRemarks() { return clearanceReviewRemarks; }
    public void setClearanceReviewRemarks(String clearanceReviewRemarks) { this.clearanceReviewRemarks = clearanceReviewRemarks; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
