package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** Authority-wise sub-batch of a monthly cycle. The authority columns are a FROZEN snapshot taken at forwarding (database trigger enforces it). */
@Entity
@Table(name = "late_condonation_batches")
public class LateCondonationBatch {
    public enum Type { HOD, CVO, REGIONAL_MANAGER, HOD_OPERATIONS_MARKETING }
    public enum Status { FORWARDED, PARTIALLY_DECIDED, DECIDED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "cycle_id", nullable = false, updatable = false) private Long cycleId;
    @Enumerated(EnumType.STRING) @Column(name = "authority_type", nullable = false, length = 30, updatable = false) private Type authorityType;
    @Column(name = "authority_employee_id", nullable = false, updatable = false) private Long authorityEmployeeId;
    @Column(name = "authority_employee_code", nullable = false, updatable = false) private String authorityEmployeeCode;
    @Column(name = "authority_name", nullable = false, updatable = false) private String authorityName;
    @Column(name = "authority_role_code", nullable = false, updatable = false) private String authorityRoleCode;
    @Column(name = "authority_designation", updatable = false) private String authorityDesignation;
    @Column(name = "routing_rule", nullable = false, updatable = false) private String routingRule;
    @Column(name = "scope_label", updatable = false) private String scopeLabel;
    @Column(name = "forwarded_at", nullable = false, updatable = false) private Instant forwardedAt = Instant.now();
    @Column(name = "forwarded_by_employee_id", nullable = false, updatable = false) private Long forwardedBy;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 24) private Status status = Status.FORWARDED;

    protected LateCondonationBatch() { }
    public LateCondonationBatch(Long cycleId, Type type, Employee authority, String roleCode, String rule, String scope, Long forwardedBy) {
        this.cycleId = cycleId; this.authorityType = type; this.authorityEmployeeId = authority.getId(); this.authorityEmployeeCode = authority.getEmployeeCode();
        this.authorityName = authority.getFullName(); this.authorityRoleCode = roleCode;
        this.authorityDesignation = authority.getDesignation() == null ? null : authority.getDesignation().getTitle();
        this.routingRule = rule; this.scopeLabel = scope; this.forwardedBy = forwardedBy;
    }

    public Long getId() { return id; }
    public Long getCycleId() { return cycleId; }
    public Type getAuthorityType() { return authorityType; }
    public Long getAuthorityEmployeeId() { return authorityEmployeeId; }
    public String getAuthorityEmployeeCode() { return authorityEmployeeCode; }
    public String getAuthorityName() { return authorityName; }
    public String getAuthorityRoleCode() { return authorityRoleCode; }
    public String getAuthorityDesignation() { return authorityDesignation; }
    public String getRoutingRule() { return routingRule; }
    public String getScopeLabel() { return scopeLabel; }
    public Instant getForwardedAt() { return forwardedAt; }
    public Status getStatus() { return status; }
    public void setStatus(Status s) { status = s; }
}
