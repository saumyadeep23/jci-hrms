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
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * An approved R&P promotion rule set: defines which sanctioned group/grade an employee
 * may be promoted to from a given feeder group/grade.  This is configuration only —
 * no incumbency, payroll, leave, or APAR row is created or altered here.
 */
@Entity
@Table(name = "post_rp_promotion_rule_sets")
@SQLRestriction("deleted_at IS NULL")
public class RpPromotionRuleSet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_set_code", nullable = false, unique = true, length = 30)
    private String ruleSetCode;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "cadre", nullable = false, length = 20)
    private Cadre cadre;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ro_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre dpc;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "feeder_group_id", nullable = false)
    private SanctionedScaleGroup feederGroup;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_group_id", nullable = false)
    private SanctionedScaleGroup targetGroup;

    @Enumerated(EnumType.STRING)
    @Column(name = "promotion_mode", nullable = false, length = 12)
    private RpPromotionMode promotionMode;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "source_reference", nullable = false, length = 200)
    private String sourceReference;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private RpRuleSetStatus status = RpRuleSetStatus.ACTIVE;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "post_rp_rule_set_feeder_scales",
            joinColumns = @JoinColumn(name = "rule_set_id"),
            inverseJoinColumns = @JoinColumn(name = "grade_scale_id")
    )
    private List<GradeScaleMaster> feederScales = new ArrayList<>();

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "post_rp_rule_set_target_scales",
            joinColumns = @JoinColumn(name = "rule_set_id"),
            inverseJoinColumns = @JoinColumn(name = "grade_scale_id")
    )
    private List<GradeScaleMaster> targetScales = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "predecessor_id")
    private Long predecessorId;

    protected RpPromotionRuleSet() {}

    public RpPromotionRuleSet(String ruleSetCode, String title, Cadre cadre,
                               Department department, RegionalOffice regionalOffice,
                               DepartmentalPurchaseCentre dpc,
                               SanctionedScaleGroup feederGroup, SanctionedScaleGroup targetGroup,
                               RpPromotionMode promotionMode,
                               LocalDate effectiveFrom, LocalDate effectiveTo,
                               String sourceReference, String remarks) {
        this.ruleSetCode = ruleSetCode;
        this.title = title;
        this.cadre = cadre;
        this.department = department;
        this.regionalOffice = regionalOffice;
        this.dpc = dpc;
        this.feederGroup = feederGroup;
        this.targetGroup = targetGroup;
        this.promotionMode = promotionMode;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = effectiveTo;
        this.sourceReference = sourceReference;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public String getRuleSetCode() { return ruleSetCode; }
    public String getTitle() { return title; }
    public Cadre getCadre() { return cadre; }
    public Department getDepartment() { return department; }
    public RegionalOffice getRegionalOffice() { return regionalOffice; }
    public DepartmentalPurchaseCentre getDpc() { return dpc; }
    public SanctionedScaleGroup getFeederGroup() { return feederGroup; }
    public SanctionedScaleGroup getTargetGroup() { return targetGroup; }
    public RpPromotionMode getPromotionMode() { return promotionMode; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public String getSourceReference() { return sourceReference; }
    public String getRemarks() { return remarks; }
    public RpRuleSetStatus getStatus() { return status; }
    public Long getVersion() { return version; }
    public List<GradeScaleMaster> getFeederScales() { return feederScales; }
    public List<GradeScaleMaster> getTargetScales() { return targetScales; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setTitle(String title) { this.title = title; }
    public void setSourceReference(String sourceReference) { this.sourceReference = sourceReference; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public void setStatus(RpRuleSetStatus status) { this.status = status; }
    public void setDepartment(Department department) { this.department = department; }
    public void setRegionalOffice(RegionalOffice regionalOffice) { this.regionalOffice = regionalOffice; }
    public void setDpc(DepartmentalPurchaseCentre dpc) { this.dpc = dpc; }

    public Long getPredecessorId() { return predecessorId; }
    public void setPredecessorId(Long predecessorId) { this.predecessorId = predecessorId; }
}
