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
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** A temporary, effective-dated Government LTC relaxation scheme (COVID extensions, etc.). Must have explicit effective_to. */
@Entity
@Table(name = "ltc_special_dispensations")
@EntityListeners(AuditableEntityListener.class)
public class LtcSpecialDispensation implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "scheme_ref", nullable = false, unique = true, length = 100)
    private String schemeRef;

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authority_id", nullable = false)
    private LtcPolicyAuthority authority;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    /** Mandatory: a special dispensation without an end date is a permanent rule, not a dispensation. */
    @Column(name = "effective_to", nullable = false)
    private LocalDate effectiveTo;

    @Column(name = "applicability", columnDefinition = "TEXT")
    private String applicability;

    @Column(name = "rule_effect", nullable = false, columnDefinition = "TEXT")
    private String ruleEffect;

    /** Typed effect of this dispensation — must be set; null effectType is treated as SPECIAL_DISPENSATION_UNRESOLVED. */
    @Enumerated(EnumType.STRING)
    @Column(name = "effect_type", length = 40)
    private in.gov.jci.hrms.entity.LtcDispensationEffectType effectType;

    @Column(name = "effect_parameters", columnDefinition = "TEXT")
    private String effectParameters;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private LtcAuthorityStatus status = LtcAuthorityStatus.ACTIVE;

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

    @Override public String auditEntityName() { return "LtcSpecialDispensation"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        var m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("schemeRef", schemeRef);
        m.put("status", status);
        m.put("effectiveFrom", effectiveFrom);
        m.put("effectiveTo", effectiveTo);
        return m;
    }

    public Long getId() { return id; }
    public String getSchemeRef() { return schemeRef; }
    public void setSchemeRef(String schemeRef) { this.schemeRef = schemeRef; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public LtcPolicyAuthority getAuthority() { return authority; }
    public void setAuthority(LtcPolicyAuthority authority) { this.authority = authority; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public String getApplicability() { return applicability; }
    public void setApplicability(String applicability) { this.applicability = applicability; }
    public String getRuleEffect() { return ruleEffect; }
    public void setRuleEffect(String ruleEffect) { this.ruleEffect = ruleEffect; }
    public in.gov.jci.hrms.entity.LtcDispensationEffectType getEffectType() { return effectType; }
    public void setEffectType(in.gov.jci.hrms.entity.LtcDispensationEffectType effectType) { this.effectType = effectType; }
    public String getEffectParameters() { return effectParameters; }
    public void setEffectParameters(String effectParameters) { this.effectParameters = effectParameters; }
    public LtcAuthorityStatus getStatus() { return status; }
    public void setStatus(LtcAuthorityStatus status) { this.status = status; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Long getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Long approvedBy) { this.approvedBy = approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
