package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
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
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * POST-06 maker-checker request for an effective-dated DoPT roster mapping.
 *
 * <p>Lifecycle: DRAFT → SUBMITTED → APPROVED or REJECTED
 *              DRAFT/SUBMITTED → WITHDRAWN
 *
 * <p>submitted_by and reviewed_by store the JWT subject (username). Self-approval
 * is rejected at the service layer; the DB CHECK constraint is a backstop.
 *
 * <p>The DB partial unique index (V144) enforces at most one active (DRAFT or
 * SUBMITTED) request per sanctioned seat.
 */
@Entity
@Table(name = "post_roster_mapping_requests")
@EntityListeners(AuditableEntityListener.class)
public class PostRosterMappingRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @Column(name = "roster_category", length = 10)
    private String rosterCategory;

    @Column(name = "roster_point_reference", length = 20)
    private String rosterPointReference;

    @Column(name = "liaison_officer_reference", length = 200)
    private String liaisonOfficerReference;

    @Column(name = "liaison_officer_employee_id")
    private Long liaisonOfficerEmployeeId;

    @Column(name = "verified_on")
    private LocalDate verifiedOn;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Column(name = "source_order_reference", length = 200)
    private String sourceOrderReference;

    @Column(name = "source_order_date")
    private LocalDate sourceOrderDate;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PostRosterMappingRequestStatus status = PostRosterMappingRequestStatus.DRAFT;

    @Column(name = "submitted_by", length = 100)
    private String submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_by", length = 100)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", columnDefinition = "TEXT")
    private String reviewRemarks;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PostRosterMappingRequest() {
    }

    public PostRosterMappingRequest(String requestNumber, PostMaster post) {
        this.requestNumber = requestNumber;
        this.post = post;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public PostMaster getPost() { return post; }

    public String getRosterCategory() { return rosterCategory; }
    public void setRosterCategory(String rosterCategory) { this.rosterCategory = rosterCategory; }

    public String getRosterPointReference() { return rosterPointReference; }
    public void setRosterPointReference(String rosterPointReference) { this.rosterPointReference = rosterPointReference; }

    public String getLiaisonOfficerReference() { return liaisonOfficerReference; }
    public void setLiaisonOfficerReference(String liaisonOfficerReference) { this.liaisonOfficerReference = liaisonOfficerReference; }

    public Long getLiaisonOfficerEmployeeId() { return liaisonOfficerEmployeeId; }
    public void setLiaisonOfficerEmployeeId(Long liaisonOfficerEmployeeId) { this.liaisonOfficerEmployeeId = liaisonOfficerEmployeeId; }

    public LocalDate getVerifiedOn() { return verifiedOn; }
    public void setVerifiedOn(LocalDate verifiedOn) { this.verifiedOn = verifiedOn; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public String getSourceOrderReference() { return sourceOrderReference; }
    public void setSourceOrderReference(String sourceOrderReference) { this.sourceOrderReference = sourceOrderReference; }

    public LocalDate getSourceOrderDate() { return sourceOrderDate; }
    public void setSourceOrderDate(LocalDate sourceOrderDate) { this.sourceOrderDate = sourceOrderDate; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public PostRosterMappingRequestStatus getStatus() { return status; }
    public void setStatus(PostRosterMappingRequestStatus status) { this.status = status; }

    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }

    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override public String auditEntityName() { return "PostRosterMappingRequest"; }
    @Override public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestNumber", requestNumber);
        m.put("postId", post != null ? post.getId() : null);
        m.put("rosterCategory", rosterCategory);
        m.put("rosterPointReference", rosterPointReference);
        m.put("liaisonOfficerEmployeeId", liaisonOfficerEmployeeId);
        m.put("verifiedOn", verifiedOn);
        m.put("effectiveFrom", effectiveFrom);
        m.put("status", status);
        m.put("submittedBy", submittedBy);
        m.put("reviewedBy", reviewedBy);
        return m;
    }
}
