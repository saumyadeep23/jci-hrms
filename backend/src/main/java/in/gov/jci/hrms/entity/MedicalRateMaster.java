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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MED-1: effective-dated, versioned, source-referenced medical policy/rate reference row.
 * {@code gradeScale} null means the row applies to every grade. Maker-checker: a row is created
 * PENDING_REVIEW by {@code submittedBy}; a different employee ({@code reviewedBy}) either
 * approves it (status ACTIVE, superseding any prior ACTIVE row for the same
 * category/itemCode/gradeScale key) or rejects it (status REJECTED) - see
 * {@link in.gov.jci.hrms.service.MedicalRateMasterService}. No row is seeded ACTIVE; real
 * approved values are imported only once the source documents named in
 * docs/medical/MEDICAL_REIMBURSEMENT_BASELINE.md are fully transcribed and verified.
 */
@Entity
@Table(name = "medical_rate_masters")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class MedicalRateMaster implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20)
    private MedicalRateCategory category;

    @Column(name = "item_code", nullable = false, length = 60)
    private String itemCode;

    @Column(name = "item_name", nullable = false, length = 200)
    private String itemName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grade_scale_id")
    private GradeScaleMaster gradeScale;

    @Column(name = "unit", nullable = false, length = 30)
    private String unit;

    @Column(name = "rate_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal rateAmount;

    @Column(name = "recurrence_months")
    private Integer recurrenceMonths;

    @Column(name = "conditions", length = 1000)
    private String conditions;

    @Column(name = "provider_conditions", length = 1000)
    private String providerConditions;

    @Column(name = "source_document", nullable = false, length = 300)
    private String sourceDocument;

    @Column(name = "source_page", length = 50)
    private String sourcePage;

    @Column(name = "amendment_reference", length = 300)
    private String amendmentReference;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MedicalRateMasterStatus status = MedicalRateMasterStatus.PENDING_REVIEW;

    @Column(name = "version", nullable = false)
    private int version = 1;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submitted_by", nullable = false, updatable = false)
    private Employee submittedBy;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt = Instant.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private Employee reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", length = 1000)
    private String reviewRemarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "superseded_by_id")
    private MedicalRateMaster supersededBy;

    @Column(name = "superseded_at")
    private Instant supersededAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected MedicalRateMaster() {
    }

    public MedicalRateMaster(MedicalRateCategory category, String itemCode, String itemName, GradeScaleMaster gradeScale,
                              String unit, BigDecimal rateAmount, String sourceDocument, LocalDate effectiveFrom,
                              Employee submittedBy) {
        this.category = category;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.gradeScale = gradeScale;
        this.unit = unit;
        this.rateAmount = rateAmount;
        this.sourceDocument = sourceDocument;
        this.effectiveFrom = effectiveFrom;
        this.submittedBy = submittedBy;
    }

    public Long getId() { return id; }
    public MedicalRateCategory getCategory() { return category; }
    public String getItemCode() { return itemCode; }
    public String getItemName() { return itemName; }
    public GradeScaleMaster getGradeScale() { return gradeScale; }
    public String getUnit() { return unit; }
    public BigDecimal getRateAmount() { return rateAmount; }
    public Integer getRecurrenceMonths() { return recurrenceMonths; }
    public void setRecurrenceMonths(Integer recurrenceMonths) { this.recurrenceMonths = recurrenceMonths; }
    public String getConditions() { return conditions; }
    public void setConditions(String conditions) { this.conditions = conditions; }
    public String getProviderConditions() { return providerConditions; }
    public void setProviderConditions(String providerConditions) { this.providerConditions = providerConditions; }
    public String getSourceDocument() { return sourceDocument; }
    public String getSourcePage() { return sourcePage; }
    public void setSourcePage(String sourcePage) { this.sourcePage = sourcePage; }
    public String getAmendmentReference() { return amendmentReference; }
    public void setAmendmentReference(String amendmentReference) { this.amendmentReference = amendmentReference; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public MedicalRateMasterStatus getStatus() { return status; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
    public Employee getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Employee getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public MedicalRateMaster getSupersededBy() { return supersededBy; }
    public Instant getSupersededAt() { return supersededAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }

    public void approve(Employee reviewer, Instant at, String remarks) {
        this.status = MedicalRateMasterStatus.ACTIVE;
        this.reviewedBy = reviewer;
        this.reviewedAt = at;
        this.reviewRemarks = remarks;
    }

    public void reject(Employee reviewer, Instant at, String remarks) {
        this.status = MedicalRateMasterStatus.REJECTED;
        this.reviewedBy = reviewer;
        this.reviewedAt = at;
        this.reviewRemarks = remarks;
    }

    public void supersede(MedicalRateMaster by, Instant at) {
        this.status = MedicalRateMasterStatus.SUPERSEDED;
        this.supersededBy = by;
        this.supersededAt = at;
    }

    public void markInactive() {
        this.status = MedicalRateMasterStatus.INACTIVE;
    }

    @Override
    public String auditEntityName() {
        return "MedicalRateMaster";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("category", category);
        snapshot.put("itemCode", itemCode);
        snapshot.put("itemName", itemName);
        snapshot.put("gradeScaleId", gradeScale != null ? gradeScale.getId() : null);
        snapshot.put("unit", unit);
        snapshot.put("rateAmount", rateAmount);
        snapshot.put("sourceDocument", sourceDocument);
        snapshot.put("effectiveFrom", effectiveFrom);
        snapshot.put("effectiveTo", effectiveTo);
        snapshot.put("status", status);
        snapshot.put("version", version);
        snapshot.put("submittedById", submittedBy != null ? submittedBy.getId() : null);
        snapshot.put("reviewedById", reviewedBy != null ? reviewedBy.getId() : null);
        snapshot.put("supersededById", supersededBy != null ? supersededBy.getId() : null);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
