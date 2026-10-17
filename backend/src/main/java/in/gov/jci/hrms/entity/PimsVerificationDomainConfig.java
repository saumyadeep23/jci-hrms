package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Configurable per-domain verification rules. Defaults are placeholders pending JCI business confirmation. */
@Entity
@Table(name = "pims_verification_domain_config")
@EntityListeners(AuditableEntityListener.class)
public class PimsVerificationDomainConfig implements Auditable {
    @Id @Enumerated(EnumType.STRING) @Column(length = 30) private PimsVerificationDomain domain;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "evidence_required", nullable = false) private boolean evidenceRequired;
    @Column(name = "distinct_verifier_required", nullable = false) private boolean distinctVerifierRequired;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "updated_by") private Employee updatedBy;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();
    @Version @Column(nullable = false) private Long version;

    protected PimsVerificationDomainConfig() {}

    public void update(boolean active, boolean evidenceRequired, boolean distinctVerifierRequired, Employee actor) {
        this.active = active; this.evidenceRequired = evidenceRequired; this.distinctVerifierRequired = distinctVerifierRequired;
        this.updatedBy = actor; this.updatedAt = Instant.now();
    }

    public PimsVerificationDomain getDomain() { return domain; } public boolean isActive() { return active; } public boolean isEvidenceRequired() { return evidenceRequired; }
    public boolean isDistinctVerifierRequired() { return distinctVerifierRequired; } public Long getVersion() { return version; }

    @Override public String auditEntityName() { return "PimsVerificationDomainConfig"; }
    @Override public Long auditEntityId() { return domain == null ? null : (long) domain.ordinal() + 1; }
    @Override public Map<String, Object> auditSnapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("domain", domain); s.put("active", active); s.put("evidenceRequired", evidenceRequired); s.put("distinctVerifierRequired", distinctVerifierRequired);
        return s;
    }
}
