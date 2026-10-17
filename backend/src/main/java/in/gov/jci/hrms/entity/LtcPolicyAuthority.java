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

/** An authoritative DoPT/GoI/JCI LTC policy document (OM, order, or notification). */
@Entity
@Table(name = "ltc_policy_authorities")
@EntityListeners(AuditableEntityListener.class)
public class LtcPolicyAuthority implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_type", nullable = false, length = 10)
    private LtcAuthorityType authorityType;

    @Column(name = "identifier", nullable = false, length = 100)
    private String identifier;

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "issue_date", nullable = false)
    private LocalDate issueDate;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private LtcAuthorityStatus status = LtcAuthorityStatus.ACTIVE;

    @Column(name = "applicability", columnDefinition = "TEXT")
    private String applicability;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supersedes_id")
    private LtcPolicyAuthority supersedes;

    @Column(name = "source_document", length = 500)
    private String sourceDocument;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "version", nullable = false)
    private Integer version = 1;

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

    @Override public String auditEntityName() { return "LtcPolicyAuthority"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        var m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("authorityType", authorityType);
        m.put("identifier", identifier);
        m.put("status", status);
        m.put("effectiveFrom", effectiveFrom);
        m.put("effectiveTo", effectiveTo);
        m.put("version", version);
        return m;
    }

    // --- accessors ---

    public Long getId() { return id; }
    public LtcAuthorityType getAuthorityType() { return authorityType; }
    public void setAuthorityType(LtcAuthorityType authorityType) { this.authorityType = authorityType; }
    public String getIdentifier() { return identifier; }
    public void setIdentifier(String identifier) { this.identifier = identifier; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public LocalDate getIssueDate() { return issueDate; }
    public void setIssueDate(LocalDate issueDate) { this.issueDate = issueDate; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public LtcAuthorityStatus getStatus() { return status; }
    public void setStatus(LtcAuthorityStatus status) { this.status = status; }
    public String getApplicability() { return applicability; }
    public void setApplicability(String applicability) { this.applicability = applicability; }
    public LtcPolicyAuthority getSupersedes() { return supersedes; }
    public void setSupersedes(LtcPolicyAuthority supersedes) { this.supersedes = supersedes; }
    public String getSourceDocument() { return sourceDocument; }
    public void setSourceDocument(String sourceDocument) { this.sourceDocument = sourceDocument; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Long getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Long approvedBy) { this.approvedBy = approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public void setApprovedAt(Instant approvedAt) { this.approvedAt = approvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
