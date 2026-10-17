package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** An HR-raised exception or employee-reported discrepancy against a PIMS domain. An OPEN issue blocks verification of that domain. */
@Entity
@Table(name = "pims_verification_issues")
@EntityListeners(AuditableEntityListener.class)
public class PimsVerificationIssue implements Auditable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) private PimsVerificationDomain domain;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24) private PimsIssueSource source;
    @Column(name = "field_code", length = 60) private String fieldCode;
    @Column(nullable = false, length = 1000) private String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private PimsIssueStatus status = PimsIssueStatus.OPEN;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "raised_by", nullable = false) private Employee raisedBy;
    @Column(name = "raised_at", nullable = false) private Instant raisedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "resolved_by") private Employee resolvedBy;
    @Column(name = "resolved_at") private Instant resolvedAt;
    @Column(name = "resolution_remarks", length = 1000) private String resolutionRemarks;
    @Version @Column(nullable = false) private Long version;

    protected PimsVerificationIssue() {}

    public PimsVerificationIssue(Employee employee, PimsVerificationDomain domain, PimsIssueSource source, String fieldCode, String description, Employee raisedBy) {
        this.employee = employee; this.domain = domain; this.source = source; this.fieldCode = fieldCode; this.description = description;
        this.raisedBy = raisedBy; this.raisedAt = Instant.now();
    }

    public void resolve(Employee actor, String remarks) {
        this.status = PimsIssueStatus.RESOLVED; this.resolvedBy = actor; this.resolvedAt = Instant.now(); this.resolutionRemarks = remarks;
    }

    public Long getId() { return id; } public Employee getEmployee() { return employee; } public PimsVerificationDomain getDomain() { return domain; }
    public PimsIssueSource getSource() { return source; } public String getFieldCode() { return fieldCode; } public String getDescription() { return description; }
    public PimsIssueStatus getStatus() { return status; } public Employee getRaisedBy() { return raisedBy; } public Instant getRaisedAt() { return raisedAt; }
    public Employee getResolvedBy() { return resolvedBy; } public Instant getResolvedAt() { return resolvedAt; } public String getResolutionRemarks() { return resolutionRemarks; }
    public Long getVersion() { return version; }

    @Override public String auditEntityName() { return "PimsVerificationIssue"; }
    @Override public Long auditEntityId() { return id; }
    @Override public Map<String, Object> auditSnapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        // The free-text description is deliberately not snapshotted: it may contain personal detail.
        s.put("employeeId", employee == null ? null : employee.getId()); s.put("domain", domain); s.put("source", source); s.put("fieldCode", fieldCode); s.put("status", status);
        return s;
    }
}
