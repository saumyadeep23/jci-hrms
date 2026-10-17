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
 * Maker-checker request for post creation (CREATE_POST) or post identity
 * change (IDENTITY_CHANGE).  The maker (HR_ADMIN_PERS) submits a request;
 * the checker (HR_ADMIN) approves or rejects it.  A permanent post_number
 * and business_post_code are allocated only inside the approval transaction;
 * a draft/pending request never consumes either.
 *
 * <p>Self-approval is blocked in PostCreationRequestService: submitted_by
 * and reviewed_by are compared by username (JWT subject).
 */
@Entity
@Table(name = "post_creation_requests")
@EntityListeners(AuditableEntityListener.class)
public class PostCreationRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 30)
    private PostCreationRequestType requestType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private PostCreationRequestStatus status = PostCreationRequestStatus.PENDING_APPROVAL;

    /** Null for CREATE_POST; points to the post being changed for IDENTITY_CHANGE. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_post_id")
    private PostMaster targetPost;

    @Column(name = "proposed_title", length = 150)
    private String proposedTitle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_department_id")
    private Department proposedDepartment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_designation_id")
    private Designation proposedDesignation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_ro_id")
    private RegionalOffice proposedRegionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_dpc_id")
    private DepartmentalPurchaseCentre proposedDpc;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_operational_reporting_post_id")
    private PostMaster proposedOperationalReportingPost;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_administrative_reporting_post_id")
    private PostMaster proposedAdministrativeReportingPost;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_accepting_authority_post_id")
    private PostMaster proposedAcceptingAuthorityPost;

    /** Release 5: optional link to the sanctioned scale group this post should be assigned to on approval. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_sanctioned_group_id")
    private SanctionedScaleGroup proposedSanctionedGroup;

    @Column(name = "unmapped_reason_code", length = 40)
    private String unmappedReasonCode;

    @Column(name = "unmapped_justification", columnDefinition = "TEXT")
    private String unmappedJustification;

    /** Derived from proposedRegionalOffice.code at submission time and stored for audit. */
    @Column(name = "proposed_unit_segment", length = 20)
    private String proposedUnitSegment;

    /** Scale code from GradeScaleMaster, provided by the maker and validated. */
    @Column(name = "proposed_grade_segment", length = 20)
    private String proposedGradeSegment;

    @Column(name = "proposed_is_budgeted", nullable = false)
    private boolean proposedBudgeted = true;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Column(name = "order_reference", length = 200)
    private String orderReference;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "submitted_by", nullable = false, length = 100)
    private String submittedBy;

    @Column(name = "submitted_at", nullable = false)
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

    protected PostCreationRequest() {
    }

    public PostCreationRequest(String requestNumber, PostCreationRequestType requestType,
                                PostMaster targetPost, String proposedTitle,
                                Department proposedDepartment, Designation proposedDesignation,
                                RegionalOffice proposedRegionalOffice, DepartmentalPurchaseCentre proposedDpc,
                                String proposedUnitSegment, String proposedGradeSegment,
                                boolean proposedBudgeted, LocalDate effectiveFrom,
                                String orderReference, String reason, String submittedBy) {
        this.requestNumber = requestNumber;
        this.requestType = requestType;
        this.targetPost = targetPost;
        this.proposedTitle = proposedTitle;
        this.proposedDepartment = proposedDepartment;
        this.proposedDesignation = proposedDesignation;
        this.proposedRegionalOffice = proposedRegionalOffice;
        this.proposedDpc = proposedDpc;
        this.proposedUnitSegment = proposedUnitSegment;
        this.proposedGradeSegment = proposedGradeSegment;
        this.proposedBudgeted = proposedBudgeted;
        this.effectiveFrom = effectiveFrom;
        this.orderReference = orderReference;
        this.reason = reason;
        this.submittedBy = submittedBy;
        this.submittedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public PostCreationRequestType getRequestType() { return requestType; }
    public PostCreationRequestStatus getStatus() { return status; }
    public void setStatus(PostCreationRequestStatus status) { this.status = status; }
    public PostMaster getTargetPost() { return targetPost; }
    public String getProposedTitle() { return proposedTitle; }
    public Department getProposedDepartment() { return proposedDepartment; }
    public Designation getProposedDesignation() { return proposedDesignation; }
    public RegionalOffice getProposedRegionalOffice() { return proposedRegionalOffice; }
    public DepartmentalPurchaseCentre getProposedDpc() { return proposedDpc; }
    public PostMaster getProposedOperationalReportingPost() { return proposedOperationalReportingPost; }
    public void setProposedOperationalReportingPost(PostMaster p) { this.proposedOperationalReportingPost = p; }
    public PostMaster getProposedAdministrativeReportingPost() { return proposedAdministrativeReportingPost; }
    public void setProposedAdministrativeReportingPost(PostMaster p) { this.proposedAdministrativeReportingPost = p; }
    public PostMaster getProposedAcceptingAuthorityPost() { return proposedAcceptingAuthorityPost; }
    public void setProposedAcceptingAuthorityPost(PostMaster p) { this.proposedAcceptingAuthorityPost = p; }
    public SanctionedScaleGroup getProposedSanctionedGroup() { return proposedSanctionedGroup; }
    public void setProposedSanctionedGroup(SanctionedScaleGroup g) { this.proposedSanctionedGroup = g; }
    public String getUnmappedReasonCode() { return unmappedReasonCode; }
    public void setUnmappedReasonCode(String value) { this.unmappedReasonCode = value; }
    public String getUnmappedJustification() { return unmappedJustification; }
    public void setUnmappedJustification(String value) { this.unmappedJustification = value; }
    public String getProposedUnitSegment() { return proposedUnitSegment; }
    public String getProposedGradeSegment() { return proposedGradeSegment; }
    public boolean isProposedBudgeted() { return proposedBudgeted; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public String getOrderReference() { return orderReference; }
    public String getReason() { return reason; }
    public String getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override
    public String auditEntityName() { return "PostCreationRequest"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestNumber", requestNumber);
        m.put("requestType", requestType);
        m.put("status", status);
        m.put("targetPostId", targetPost != null ? targetPost.getId() : null);
        m.put("proposedTitle", proposedTitle);
        m.put("proposedDepartmentId", proposedDepartment != null ? proposedDepartment.getId() : null);
        m.put("proposedDesignationId", proposedDesignation != null ? proposedDesignation.getId() : null);
        m.put("proposedUnitSegment", proposedUnitSegment);
        m.put("proposedGradeSegment", proposedGradeSegment);
        m.put("proposedOperationalReportingPostId",
                proposedOperationalReportingPost != null ? proposedOperationalReportingPost.getId() : null);
        m.put("proposedAdministrativeReportingPostId",
                proposedAdministrativeReportingPost != null ? proposedAdministrativeReportingPost.getId() : null);
        m.put("proposedAcceptingAuthorityPostId",
                proposedAcceptingAuthorityPost != null ? proposedAcceptingAuthorityPost.getId() : null);
        m.put("proposedSanctionedGroupId", proposedSanctionedGroup != null ? proposedSanctionedGroup.getId() : null);
        m.put("unmappedReasonCode", unmappedReasonCode);
        m.put("unmappedJustification", unmappedJustification);
        m.put("status", status);
        m.put("submittedBy", submittedBy);
        m.put("reviewedBy", reviewedBy);
        return m;
    }
}
