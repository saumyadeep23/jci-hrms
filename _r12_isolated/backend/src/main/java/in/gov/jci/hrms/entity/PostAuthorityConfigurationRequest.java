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
 * POST-08 maker-checker request for an effective-dated post-based authority configuration
 * or deassignment.
 *
 * <p>Lifecycle: DRAFT -&gt; SUBMITTED -&gt; APPROVED / REJECTED / RETURNED
 *              RETURNED -&gt; SUBMITTED (maker revises and resubmits)
 *              DRAFT/SUBMITTED/RETURNED -&gt; WITHDRAWN
 *
 * <p>submittedBy/reviewedBy store the JWT subject (username); self-approval is rejected at the
 * service layer, with the DB CHECK constraint (V147) as a backstop.
 *
 * <p>requestType CREATE configures {@code post} as the authority-holding post for the scope
 * described by department/regionalOffice/dpc (+hodPrecedence for HOD); requestType DEASSIGN
 * end-dates the existing {@link PostAuthorityConfiguration} row named by
 * targetConfiguration, using effectiveTo as the end date. Scope shape per authorityType is
 * enforced by the V147 CHECK constraint and mirrored in PostAuthorityConfigurationService.
 */
@Entity
@Table(name = "post_authority_configuration_requests")
@EntityListeners(AuditableEntityListener.class)
public class PostAuthorityConfigurationRequest implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 10)
    private PostAuthorityConfigurationRequestType requestType = PostAuthorityConfigurationRequestType.CREATE;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_type", nullable = false, length = 30)
    private PostAuthorityType authorityType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    /** DEASSIGN only: the currently-effective configuration row this request will end-date. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_configuration_id")
    private PostAuthorityConfiguration targetConfiguration;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "regional_office_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre dpc;

    /** HOD only: lower value = evaluated first. Required at submit for HOD, must stay NULL otherwise. */
    @Column(name = "hod_precedence")
    private Integer hodPrecedence;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    /** DEASSIGN only: the end date to apply to the target configuration's effectiveTo. */
    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "source_reference", length = 200)
    private String sourceReference;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PostAuthorityConfigurationRequestStatus status = PostAuthorityConfigurationRequestStatus.DRAFT;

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

    protected PostAuthorityConfigurationRequest() {
    }

    public PostAuthorityConfigurationRequest(String requestNumber, PostAuthorityConfigurationRequestType requestType,
                                              PostAuthorityType authorityType, PostMaster post) {
        this.requestNumber = requestNumber;
        this.requestType = requestType;
        this.authorityType = authorityType;
        this.post = post;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public PostAuthorityConfigurationRequestType getRequestType() { return requestType; }
    public PostAuthorityType getAuthorityType() { return authorityType; }
    public PostMaster getPost() { return post; }

    public PostAuthorityConfiguration getTargetConfiguration() { return targetConfiguration; }
    public void setTargetConfiguration(PostAuthorityConfiguration targetConfiguration) { this.targetConfiguration = targetConfiguration; }

    public Department getDepartment() { return department; }
    public void setDepartment(Department department) { this.department = department; }

    public RegionalOffice getRegionalOffice() { return regionalOffice; }
    public void setRegionalOffice(RegionalOffice regionalOffice) { this.regionalOffice = regionalOffice; }

    public DepartmentalPurchaseCentre getDpc() { return dpc; }
    public void setDpc(DepartmentalPurchaseCentre dpc) { this.dpc = dpc; }

    public Integer getHodPrecedence() { return hodPrecedence; }
    public void setHodPrecedence(Integer hodPrecedence) { this.hodPrecedence = hodPrecedence; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }

    public String getSourceReference() { return sourceReference; }
    public void setSourceReference(String sourceReference) { this.sourceReference = sourceReference; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public PostAuthorityConfigurationRequestStatus getStatus() { return status; }
    public void setStatus(PostAuthorityConfigurationRequestStatus status) { this.status = status; }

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

    @Override public String auditEntityName() { return "PostAuthorityConfigurationRequest"; }
    @Override public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestNumber", requestNumber);
        m.put("requestType", requestType);
        m.put("authorityType", authorityType);
        m.put("postId", post != null ? post.getId() : null);
        m.put("targetConfigurationId", targetConfiguration != null ? targetConfiguration.getId() : null);
        m.put("departmentId", department != null ? department.getId() : null);
        m.put("regionalOfficeId", regionalOffice != null ? regionalOffice.getId() : null);
        m.put("dpcId", dpc != null ? dpc.getId() : null);
        m.put("hodPrecedence", hodPrecedence);
        m.put("effectiveFrom", effectiveFrom);
        m.put("effectiveTo", effectiveTo);
        m.put("status", status);
        m.put("submittedBy", submittedBy);
        m.put("reviewedBy", reviewedBy);
        return m;
    }
}
