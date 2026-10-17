package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "seniority_representations")
public class SeniorityRepresentation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "version_id", nullable = false) private UUID versionId;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "version_entry_id", nullable = false) private SeniorityVersionEntry versionEntry;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Column(name = "claim", nullable = false, columnDefinition = "TEXT") private String claim;
    @Column(name = "status", nullable = false, length = 20) private String status = "SUBMITTED";
    @Column(name = "decided_by", length = 100) private String decidedBy;
    @Column(name = "decided_by_role", length = 80) private String decidedByRole;
    @Column(name = "decided_at") private Instant decidedAt;
    @Column(name = "decision_remarks", columnDefinition = "TEXT") private String decisionRemarks;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "corrected_entry_json", columnDefinition = "jsonb") private String correctedEntryJson;
    @Column(name = "submitted_at", nullable = false) private Instant submittedAt = Instant.now();
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected SeniorityRepresentation() {}

    public SeniorityRepresentation(SeniorityVersionEntry entry, Employee employee, String claim) {
        if (!entry.getEmployee().getId().equals(employee.getId()))
            throw new IllegalArgumentException("Employees may only submit representations on their own entry");
        this.versionId = entry.getVersion().getId();
        this.versionEntry = entry; this.employee = employee; this.claim = claim;
    }

    public void decide(String decision, String actor, String role, String remarks, String correctedEntryJson) {
        if (!"ACCEPTED".equals(decision) && !"REJECTED".equals(decision) && !"RETURNED".equals(decision))
            throw new IllegalArgumentException("Decision must be ACCEPTED, REJECTED or RETURNED");
        this.status = decision; this.decidedBy = actor; this.decidedByRole = role;
        this.decidedAt = Instant.now(); this.decisionRemarks = remarks;
        if ("ACCEPTED".equals(decision)) this.correctedEntryJson = correctedEntryJson;
    }

    public Long getId() { return id; }
    public UUID getVersionId() { return versionId; }
    public SeniorityVersionEntry getVersionEntry() { return versionEntry; }
    public Employee getEmployee() { return employee; }
    public String getClaim() { return claim; }
    public String getStatus() { return status; }
    public String getDecidedBy() { return decidedBy; }
    public String getDecidedByRole() { return decidedByRole; }
    public Instant getDecidedAt() { return decidedAt; }
    public String getDecisionRemarks() { return decisionRemarks; }
    public String getCorrectedEntryJson() { return correctedEntryJson; }
    public Instant getSubmittedAt() { return submittedAt; }
    public boolean isResolved() { return !"SUBMITTED".equals(status) && !"RETURNED".equals(status); }
}
