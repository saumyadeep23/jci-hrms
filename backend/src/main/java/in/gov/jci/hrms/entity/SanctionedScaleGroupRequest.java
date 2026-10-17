package in.gov.jci.hrms.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Maker-checker request for the sanctioned-scale-group workflow.
 * One row per workflow action (create, amend, activate, deactivate).
 * Approved requests are the durable audit trail for what changed and when.
 */
@Entity
@Table(name = "sanctioned_scale_group_requests")
public class SanctionedScaleGroupRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 20)
    private SanctionedGroupRequestType requestType;

    /** Null for CREATE_GROUP; points to the group being acted upon. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_group_id")
    private SanctionedScaleGroup targetGroup;

    @Column(name = "proposed_group_code", length = 30)
    private String proposedGroupCode;

    @Column(name = "proposed_title", length = 200)
    private String proposedTitle;

    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_cadre", length = 20)
    private Cadre proposedCadre;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_department_id")
    private Department proposedDepartment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_ro_id")
    private RegionalOffice proposedRegionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_dpc_id")
    private DepartmentalPurchaseCentre proposedDpc;

    @Column(name = "proposed_sanctioned_number")
    private Integer proposedSanctionedNumber;

    @Column(name = "proposed_effective_from")
    private LocalDate proposedEffectiveFrom;

    @Column(name = "proposed_source_reference", length = 200)
    private String proposedSourceReference;

    @Column(name = "proposed_remarks", columnDefinition = "TEXT")
    private String proposedRemarks;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "sanctioned_scale_group_request_grade_scales",
        joinColumns = @JoinColumn(name = "request_id"),
        inverseJoinColumns = @JoinColumn(name = "grade_scale_id")
    )
    private List<GradeScaleMaster> proposedGradeScales = new ArrayList<>();

    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<SanctionedScaleGroupRequestCombination> proposedCombinations = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private SanctionedGroupRequestStatus status = SanctionedGroupRequestStatus.SUBMITTED;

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

    protected SanctionedScaleGroupRequest() {}

    public SanctionedScaleGroupRequest(String requestNumber, SanctionedGroupRequestType requestType,
                                        SanctionedScaleGroup targetGroup) {
        this.requestNumber = requestNumber;
        this.requestType = requestType;
        this.targetGroup = targetGroup;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public SanctionedGroupRequestType getRequestType() { return requestType; }
    public SanctionedScaleGroup getTargetGroup() { return targetGroup; }
    public String getProposedGroupCode() { return proposedGroupCode; }
    public String getProposedTitle() { return proposedTitle; }
    public Cadre getProposedCadre() { return proposedCadre; }
    public Department getProposedDepartment() { return proposedDepartment; }
    public RegionalOffice getProposedRegionalOffice() { return proposedRegionalOffice; }
    public DepartmentalPurchaseCentre getProposedDpc() { return proposedDpc; }
    public Integer getProposedSanctionedNumber() { return proposedSanctionedNumber; }
    public LocalDate getProposedEffectiveFrom() { return proposedEffectiveFrom; }
    public String getProposedSourceReference() { return proposedSourceReference; }
    public String getProposedRemarks() { return proposedRemarks; }
    public List<GradeScaleMaster> getProposedGradeScales() { return proposedGradeScales; }
    public List<SanctionedScaleGroupRequestCombination> getProposedCombinations() { return proposedCombinations; }
    public SanctionedGroupRequestStatus getStatus() { return status; }
    public String getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setProposedGroupCode(String v) { this.proposedGroupCode = v; }
    public void setProposedTitle(String v) { this.proposedTitle = v; }
    public void setProposedCadre(Cadre v) { this.proposedCadre = v; }
    public void setProposedDepartment(Department v) { this.proposedDepartment = v; }
    public void setProposedRegionalOffice(RegionalOffice v) { this.proposedRegionalOffice = v; }
    public void setProposedDpc(DepartmentalPurchaseCentre v) { this.proposedDpc = v; }
    public void setProposedSanctionedNumber(Integer v) { this.proposedSanctionedNumber = v; }
    public void setProposedEffectiveFrom(LocalDate v) { this.proposedEffectiveFrom = v; }
    public void setProposedSourceReference(String v) { this.proposedSourceReference = v; }
    public void setProposedRemarks(String v) { this.proposedRemarks = v; }
    public void setStatus(SanctionedGroupRequestStatus v) { this.status = v; }
    public void setSubmittedBy(String v) { this.submittedBy = v; }
    public void setSubmittedAt(Instant v) { this.submittedAt = v; }
    public void setReviewedBy(String v) { this.reviewedBy = v; }
    public void setReviewedAt(Instant v) { this.reviewedAt = v; }
    public void setReviewRemarks(String v) { this.reviewRemarks = v; }
}
