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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** An effective-dated, versioned LTC policy rule governed by a policy authority document. */
@Entity
@Table(name = "ltc_policy_rules")
@EntityListeners(AuditableEntityListener.class)
public class LtcPolicyRule implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_code", nullable = false, length = 60)
    private String ruleCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 40)
    private LtcRuleType ruleType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authority_id", nullable = false)
    private LtcPolicyAuthority authority;

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "version", nullable = false)
    private Integer version = 1;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private LtcRuleStatus status = LtcRuleStatus.ACTIVE;

    @Column(name = "employment_category", length = 20)
    private String employmentCategory;

    @Column(name = "authority_confirmed", nullable = false)
    private boolean authorityConfirmed = true;

    @Column(name = "jci_applicability_confirmed", nullable = false)
    private boolean jciApplicabilityConfirmed = true;

    /** Structured parameters as a JSON string; parsed in service layer via ObjectMapper. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "parameters", nullable = false)
    private String parameters = "{}";

    @Column(name = "human_description", nullable = false, columnDefinition = "TEXT")
    private String humanDescription;

    @Column(name = "source_clause", length = 500)
    private String sourceClause;

    /** Classification of the policy source — DoPT/GoI, JCI policy decision, or JCI system resolution. */
    @Enumerated(EnumType.STRING)
    @Column(name = "source_classification", length = 30)
    private LtcSourceClassification sourceClassification;

    /** System timestamp when this rule version was superseded in the system (NOT a policy-effective date). */
    @Column(name = "superseded_at")
    private Instant supersededAt;

    /** System timestamp when this rule was revoked (distinct from supersededAt which applies only to SUPERSEDED status). */
    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Explanation note for correction records (e.g., implementation-date artifacts re-inserted as SUPERSEDED). */
    @Column(name = "correction_note", columnDefinition = "TEXT")
    private String correctionNote;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Override public String auditEntityName() { return "LtcPolicyRule"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        var m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("ruleCode", ruleCode);
        m.put("ruleType", ruleType);
        m.put("version", version);
        m.put("status", status);
        m.put("effectiveFrom", effectiveFrom);
        m.put("effectiveTo", effectiveTo);
        m.put("authorityConfirmed", authorityConfirmed);
        m.put("jciApplicabilityConfirmed", jciApplicabilityConfirmed);
        return m;
    }

    // --- accessors ---

    public Long getId() { return id; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public LtcRuleType getRuleType() { return ruleType; }
    public void setRuleType(LtcRuleType ruleType) { this.ruleType = ruleType; }
    public LtcPolicyAuthority getAuthority() { return authority; }
    public void setAuthority(LtcPolicyAuthority authority) { this.authority = authority; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public LtcRuleStatus getStatus() { return status; }
    public void setStatus(LtcRuleStatus status) { this.status = status; }
    public String getEmploymentCategory() { return employmentCategory; }
    public void setEmploymentCategory(String employmentCategory) { this.employmentCategory = employmentCategory; }
    public boolean isAuthorityConfirmed() { return authorityConfirmed; }
    public void setAuthorityConfirmed(boolean authorityConfirmed) { this.authorityConfirmed = authorityConfirmed; }
    public boolean isJciApplicabilityConfirmed() { return jciApplicabilityConfirmed; }
    public void setJciApplicabilityConfirmed(boolean jciApplicabilityConfirmed) { this.jciApplicabilityConfirmed = jciApplicabilityConfirmed; }
    public String getParameters() { return parameters; }
    public void setParameters(String parameters) { this.parameters = parameters; }
    public String getHumanDescription() { return humanDescription; }
    public void setHumanDescription(String humanDescription) { this.humanDescription = humanDescription; }
    public String getSourceClause() { return sourceClause; }
    public void setSourceClause(String sourceClause) { this.sourceClause = sourceClause; }
    public LtcSourceClassification getSourceClassification() { return sourceClassification; }
    public void setSourceClassification(LtcSourceClassification sc) { this.sourceClassification = sc; }
    public Instant getSupersededAt() { return supersededAt; }
    public void setSupersededAt(Instant supersededAt) { this.supersededAt = supersededAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }
    public String getCorrectionNote() { return correctionNote; }
    public void setCorrectionNote(String correctionNote) { this.correctionNote = correctionNote; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Long getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Long approvedBy) { this.approvedBy = approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
