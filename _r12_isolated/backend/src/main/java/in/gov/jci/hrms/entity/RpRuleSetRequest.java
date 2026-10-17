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
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Maker-checker governance row for an R&P promotion rule set change request. */
@Entity
@Table(name = "post_rp_rule_set_requests")
public class RpRuleSetRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 15)
    private RpRuleSetRequestType requestType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_rule_set_id")
    private RpPromotionRuleSet targetRuleSet;

    @Column(name = "proposed_rule_set_code", length = 30)
    private String proposedRuleSetCode;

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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_feeder_group_id")
    private SanctionedScaleGroup proposedFeederGroup;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "proposed_target_group_id")
    private SanctionedScaleGroup proposedTargetGroup;

    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_promotion_mode", length = 12)
    private RpPromotionMode proposedPromotionMode;

    @Column(name = "proposed_effective_from")
    private LocalDate proposedEffectiveFrom;

    @Column(name = "proposed_effective_to")
    private LocalDate proposedEffectiveTo;

    @Column(name = "proposed_source_reference", length = 200)
    private String proposedSourceReference;

    @Column(name = "proposed_remarks", columnDefinition = "TEXT")
    private String proposedRemarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private RpRuleSetRequestStatus status = RpRuleSetRequestStatus.SUBMITTED;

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

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "post_rp_rule_set_req_feeder_scales",
            joinColumns = @JoinColumn(name = "request_id"),
            inverseJoinColumns = @JoinColumn(name = "grade_scale_id")
    )
    private List<GradeScaleMaster> proposedFeederScales = new ArrayList<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "post_rp_rule_set_req_target_scales",
            joinColumns = @JoinColumn(name = "request_id"),
            inverseJoinColumns = @JoinColumn(name = "grade_scale_id")
    )
    private List<GradeScaleMaster> proposedTargetScales = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RpRuleSetRequest() {}

    public RpRuleSetRequest(String requestNumber, RpRuleSetRequestType requestType,
                             RpPromotionRuleSet targetRuleSet) {
        this.requestNumber = requestNumber;
        this.requestType = requestType;
        this.targetRuleSet = targetRuleSet;
    }

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public RpRuleSetRequestType getRequestType() { return requestType; }
    public RpPromotionRuleSet getTargetRuleSet() { return targetRuleSet; }
    public String getProposedRuleSetCode() { return proposedRuleSetCode; }
    public String getProposedTitle() { return proposedTitle; }
    public Cadre getProposedCadre() { return proposedCadre; }
    public Department getProposedDepartment() { return proposedDepartment; }
    public RegionalOffice getProposedRegionalOffice() { return proposedRegionalOffice; }
    public DepartmentalPurchaseCentre getProposedDpc() { return proposedDpc; }
    public SanctionedScaleGroup getProposedFeederGroup() { return proposedFeederGroup; }
    public SanctionedScaleGroup getProposedTargetGroup() { return proposedTargetGroup; }
    public RpPromotionMode getProposedPromotionMode() { return proposedPromotionMode; }
    public LocalDate getProposedEffectiveFrom() { return proposedEffectiveFrom; }
    public LocalDate getProposedEffectiveTo() { return proposedEffectiveTo; }
    public String getProposedSourceReference() { return proposedSourceReference; }
    public String getProposedRemarks() { return proposedRemarks; }
    public RpRuleSetRequestStatus getStatus() { return status; }
    public String getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public Long getVersion() { return version; }
    public List<GradeScaleMaster> getProposedFeederScales() { return proposedFeederScales; }
    public List<GradeScaleMaster> getProposedTargetScales() { return proposedTargetScales; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setProposedRuleSetCode(String v) { this.proposedRuleSetCode = v; }
    public void setProposedTitle(String v) { this.proposedTitle = v; }
    public void setProposedCadre(Cadre v) { this.proposedCadre = v; }
    public void setProposedDepartment(Department v) { this.proposedDepartment = v; }
    public void setProposedRegionalOffice(RegionalOffice v) { this.proposedRegionalOffice = v; }
    public void setProposedDpc(DepartmentalPurchaseCentre v) { this.proposedDpc = v; }
    public void setProposedFeederGroup(SanctionedScaleGroup v) { this.proposedFeederGroup = v; }
    public void setProposedTargetGroup(SanctionedScaleGroup v) { this.proposedTargetGroup = v; }
    public void setProposedPromotionMode(RpPromotionMode v) { this.proposedPromotionMode = v; }
    public void setProposedEffectiveFrom(LocalDate v) { this.proposedEffectiveFrom = v; }
    public void setProposedEffectiveTo(LocalDate v) { this.proposedEffectiveTo = v; }
    public void setProposedSourceReference(String v) { this.proposedSourceReference = v; }
    public void setProposedRemarks(String v) { this.proposedRemarks = v; }
    public void setStatus(RpRuleSetRequestStatus v) { this.status = v; }
    public void setSubmittedBy(String v) { this.submittedBy = v; }
    public void setSubmittedAt(Instant v) { this.submittedAt = v; }
    public void setReviewedBy(String v) { this.reviewedBy = v; }
    public void setReviewedAt(Instant v) { this.reviewedAt = v; }
    public void setReviewRemarks(String v) { this.reviewRemarks = v; }
}
