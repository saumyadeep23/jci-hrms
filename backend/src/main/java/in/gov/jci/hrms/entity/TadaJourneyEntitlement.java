package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One grade+mode+category entitlement row under a TA/DA policy.
 * admissible=false means the row is configured but the grade is not entitled to that class.
 * Missing row means the mode/category combination is entirely unconfigured for the grade.
 */
@Entity
@Table(name = "tada_journey_entitlement")
@EntityListeners(AuditableEntityListener.class)
public class TadaJourneyEntitlement implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "policy_id", nullable = false)
    private TadaPolicy policy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "grade_scale_id", nullable = false)
    private GradeScaleMaster gradeScale;

    @Column(name = "journey_mode", nullable = false, length = 20)
    private String journeyMode;

    @Column(name = "travel_category", nullable = false, length = 30)
    private String travelCategory;

    @Column(name = "admissible", nullable = false)
    private boolean admissible = true;

    @Column(name = "travel_class_code", length = 50)
    private String classCode;

    @Column(name = "travel_class_label", length = 100)
    private String classLabel;

    @Column(name = "fare_basis", length = 30)
    private String fareBasis;

    @Column(name = "fare_limit", precision = 12, scale = 2)
    private BigDecimal fareLimit;

    @Column(name = "conditions")
    private String conditions;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "applicable_for_ltc", nullable = false)
    private boolean applicableForLtc = true;

    @Column(name = "applicable_for_tour", nullable = false)
    private boolean applicableForTour = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @jakarta.persistence.Transient
    private Instant updatedAt;

    protected TadaJourneyEntitlement() {}

    public Long getId() { return id; }
    public TadaPolicy getPolicy() { return policy; }
    public GradeScaleMaster getGradeScale() { return gradeScale; }
    public String getJourneyMode() { return journeyMode; }
    public String getTravelCategory() { return travelCategory; }
    public boolean isAdmissible() { return admissible; }
    public void setAdmissible(boolean admissible) { this.admissible = admissible; }
    public String getClassCode() { return classCode; }
    public void setClassCode(String classCode) { this.classCode = classCode; }
    public String getClassLabel() { return classLabel; }
    public void setClassLabel(String classLabel) { this.classLabel = classLabel; }
    public String getFareBasis() { return fareBasis; }
    public void setFareBasis(String fareBasis) { this.fareBasis = fareBasis; }
    public BigDecimal getFareLimit() { return fareLimit; }
    public void setFareLimit(BigDecimal fareLimit) { this.fareLimit = fareLimit; }
    public String getConditions() { return conditions; }
    public void setConditions(String conditions) { this.conditions = conditions; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isApplicableForLtc() { return applicableForLtc; }
    public boolean isApplicableForTour() { return applicableForTour; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override public String auditEntityName() { return "TadaJourneyEntitlement"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("policyId", policy != null ? policy.getId() : null);
        m.put("gradeScaleId", gradeScale != null ? gradeScale.getId() : null);
        m.put("journeyMode", journeyMode);
        m.put("travelCategory", travelCategory);
        m.put("admissible", admissible);
        m.put("classCode", classCode);
        m.put("classLabel", classLabel);
        m.put("fareBasis", fareBasis);
        m.put("fareLimit", fareLimit);
        m.put("conditions", conditions);
        m.put("active", active);
        return m;
    }
}
