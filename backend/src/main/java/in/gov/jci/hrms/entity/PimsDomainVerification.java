package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One row per (employee, domain) once formal take-on has started. State transitions are IN_PROGRESS to
 * VERIFIED_LOCKED only; the database also forbids any change to a VERIFIED_LOCKED row (V135 trigger).
 * Verifier, timestamps and lock ownership are set by the service from the authenticated principal, never by the client.
 */
@Entity
@Table(name = "pims_domain_verifications")
@EntityListeners(AuditableEntityListener.class)
public class PimsDomainVerification implements Auditable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) private PimsVerificationDomain domain;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PimsVerificationState state = PimsVerificationState.IN_PROGRESS;
    @Column(name = "nil_declared", nullable = false) private boolean nilDeclared;
    @Column(name = "draft_remarks", columnDefinition = "TEXT") private String draftRemarks;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "started_by", nullable = false) private Employee startedBy;
    @Column(name = "started_at", nullable = false) private Instant startedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "last_activity_by") private Employee lastActivityBy;
    @Column(name = "last_activity_at", nullable = false) private Instant lastActivityAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "verified_by") private Employee verifiedBy;
    @Column(name = "verified_at") private Instant verifiedAt;
    @Column(name = "verification_remarks", columnDefinition = "TEXT") private String verificationRemarks;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version @Column(nullable = false) private Long version;

    protected PimsDomainVerification() {}

    public PimsDomainVerification(Employee employee, PimsVerificationDomain domain, Employee startedBy) {
        Instant now = Instant.now();
        this.employee = employee; this.domain = domain; this.startedBy = startedBy; this.startedAt = now;
        this.lastActivityBy = startedBy; this.lastActivityAt = now; this.createdAt = now; this.updatedAt = now;
    }

    public void saveDraft(boolean nilDeclared, String remarks, Employee actor) {
        this.nilDeclared = nilDeclared; this.draftRemarks = remarks; touch(actor);
    }

    public void touch(Employee actor) {
        this.lastActivityBy = actor; this.lastActivityAt = Instant.now(); this.updatedAt = this.lastActivityAt;
    }

    public void lock(Employee verifier, String remarks) {
        this.state = PimsVerificationState.VERIFIED_LOCKED; this.verifiedBy = verifier; this.verifiedAt = Instant.now();
        this.verificationRemarks = remarks; touch(verifier);
    }

    public boolean isLocked() { return state == PimsVerificationState.VERIFIED_LOCKED; }
    public Long getId() { return id; } public Employee getEmployee() { return employee; } public PimsVerificationDomain getDomain() { return domain; }
    public PimsVerificationState getState() { return state; } public boolean isNilDeclared() { return nilDeclared; } public String getDraftRemarks() { return draftRemarks; }
    public Employee getStartedBy() { return startedBy; } public Instant getStartedAt() { return startedAt; } public Employee getLastActivityBy() { return lastActivityBy; }
    public Instant getLastActivityAt() { return lastActivityAt; } public Employee getVerifiedBy() { return verifiedBy; } public Instant getVerifiedAt() { return verifiedAt; }
    public String getVerificationRemarks() { return verificationRemarks; } public Long getVersion() { return version; }

    @Override public String auditEntityName() { return "PimsDomainVerification"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("employeeId", employee == null ? null : employee.getId()); s.put("domain", domain); s.put("state", state); s.put("nilDeclared", nilDeclared);
        s.put("verifiedBy", verifiedBy == null ? null : verifiedBy.getId()); s.put("verifiedAt", verifiedAt);
        return s;
    }
}
