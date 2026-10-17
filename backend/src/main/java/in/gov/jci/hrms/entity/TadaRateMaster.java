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
 * Pay scale, city class and effective date form the rate eligibility key.
 * designation_id is retained only as legacy-source/audit context.
 */
@Entity
@Table(name = "tada_rate_master")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(AuditableEntityListener.class)
public class TadaRateMaster implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "designation_id")
    private Designation designation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grade_scale_id")
    private GradeScaleMaster gradeScale;

    @Enumerated(EnumType.STRING)
    @Column(name = "city_class", nullable = false, length = 1, columnDefinition = "VARCHAR")
    private CityClass cityClass;

    @Column(name = "room_rent_ceiling", nullable = false, precision = 10, scale = 2)
    private BigDecimal roomRentCeiling;

    @Column(name = "daily_allowance_ceiling", nullable = false, precision = 10, scale = 2)
    private BigDecimal dailyAllowanceCeiling;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "version", nullable = false)
    private int version = 1;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TadaRateStatus status = TadaRateStatus.PUBLISHED;

    @Column(name = "submitted_by")
    private Long submittedBy;

    @Column(name = "verified_by")
    private Long verifiedBy;

    @Column(name = "published_by")
    private Long publishedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "superseded_at")
    private Instant supersededAt;

    @Column(name = "rate_key_migration_state", nullable = false, length = 30)
    private String rateKeyMigrationState = "PAY_SCALE_NATIVE";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected TadaRateMaster() {
    }

    public TadaRateMaster(GradeScaleMaster gradeScale, CityClass cityClass, BigDecimal roomRentCeiling,
                           BigDecimal dailyAllowanceCeiling, boolean active, LocalDate effectiveFrom) {
        this.gradeScale = gradeScale;
        this.cityClass = cityClass;
        this.roomRentCeiling = roomRentCeiling;
        this.dailyAllowanceCeiling = dailyAllowanceCeiling;
        this.active = active;
        this.effectiveFrom = effectiveFrom;
    }

    public Long getId() {
        return id;
    }

    public Designation getDesignation() {
        return designation;
    }

    public void setDesignation(Designation designation) {
        this.designation = designation;
    }

    public GradeScaleMaster getGradeScale() { return gradeScale; }

    public void setGradeScale(GradeScaleMaster gradeScale) { this.gradeScale = gradeScale; }

    public CityClass getCityClass() {
        return cityClass;
    }

    public void setCityClass(CityClass cityClass) {
        this.cityClass = cityClass;
    }

    public BigDecimal getRoomRentCeiling() {
        return roomRentCeiling;
    }

    public void setRoomRentCeiling(BigDecimal roomRentCeiling) {
        this.roomRentCeiling = roomRentCeiling;
    }

    public BigDecimal getDailyAllowanceCeiling() {
        return dailyAllowanceCeiling;
    }

    public void setDailyAllowanceCeiling(BigDecimal dailyAllowanceCeiling) {
        this.dailyAllowanceCeiling = dailyAllowanceCeiling;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public void setEffectiveFrom(LocalDate effectiveFrom) {
        this.effectiveFrom = effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public void setEffectiveTo(LocalDate effectiveTo) {
        this.effectiveTo = effectiveTo;
    }

    public TadaRateStatus getStatus() {
        return status;
    }

    public void setStatus(TadaRateStatus status) {
        this.status = status;
    }

    public Long getSubmittedBy() {
        return submittedBy;
    }

    public void setSubmittedBy(Long submittedBy) {
        this.submittedBy = submittedBy;
    }

    public Long getVerifiedBy() {
        return verifiedBy;
    }

    public void setVerifiedBy(Long verifiedBy) {
        this.verifiedBy = verifiedBy;
    }

    public Long getPublishedBy() {
        return publishedBy;
    }

    public void setPublishedBy(Long publishedBy) {
        this.publishedBy = publishedBy;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getSupersededAt() {
        return supersededAt;
    }

    public void setSupersededAt(Instant supersededAt) {
        this.supersededAt = supersededAt;
    }

    public String getRateKeyMigrationState() { return rateKeyMigrationState; }

    public void setRateKeyMigrationState(String rateKeyMigrationState) { this.rateKeyMigrationState = rateKeyMigrationState; }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    @Override
    public String auditEntityName() {
        return "TadaRateMaster";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("payScaleId", gradeScale != null ? gradeScale.getId() : null);
        snapshot.put("legacyDesignationId", designation != null ? designation.getId() : null);
        snapshot.put("cityClass", cityClass);
        snapshot.put("roomRentCeiling", roomRentCeiling);
        snapshot.put("dailyAllowanceCeiling", dailyAllowanceCeiling);
        snapshot.put("active", active);
        snapshot.put("version", version);
        snapshot.put("effectiveFrom", effectiveFrom);
        snapshot.put("effectiveTo", effectiveTo);
        snapshot.put("status", status);
        snapshot.put("rateKeyMigrationState", rateKeyMigrationState);
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }
}
