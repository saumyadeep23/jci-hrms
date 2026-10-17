package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reference from a domain verification to a canonical e-Personal File document. Never copies or mutates the document. */
@Entity
@Table(name = "pims_verification_evidence_links")
@EntityListeners(AuditableEntityListener.class)
public class PimsVerificationEvidenceLink implements Auditable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "verification_id", nullable = false) private PimsDomainVerification verification;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "document_id", nullable = false) private EmployeeDocument document;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "linked_by", nullable = false) private Employee linkedBy;
    @Column(name = "linked_at", nullable = false) private Instant linkedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "unlinked_by") private Employee unlinkedBy;
    @Column(name = "unlinked_at") private Instant unlinkedAt;

    protected PimsVerificationEvidenceLink() {}

    public PimsVerificationEvidenceLink(PimsDomainVerification verification, EmployeeDocument document, Employee linkedBy) {
        this.verification = verification; this.document = document; this.linkedBy = linkedBy; this.linkedAt = Instant.now();
    }

    public void unlink(Employee actor) { this.unlinkedBy = actor; this.unlinkedAt = Instant.now(); }
    public boolean isActive() { return unlinkedAt == null; }
    public Long getId() { return id; } public PimsDomainVerification getVerification() { return verification; } public EmployeeDocument getDocument() { return document; }
    public Employee getLinkedBy() { return linkedBy; } public Instant getLinkedAt() { return linkedAt; }

    @Override public String auditEntityName() { return "PimsVerificationEvidenceLink"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("verificationId", verification == null ? null : verification.getId()); s.put("documentId", document == null ? null : document.getId()); s.put("active", isActive());
        return s;
    }
}
