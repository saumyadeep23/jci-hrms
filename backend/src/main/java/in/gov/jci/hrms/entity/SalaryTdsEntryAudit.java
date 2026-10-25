package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** Immutable PREPARE/RE_PREPARE/APPROVE/REOPEN trail for one SalaryTdsEntry - same convention as PayrollTaxOverrideAudit (V245): written alongside, never instead of, the live entry write, and never updated or deleted by application code once inserted. */
@Entity
@Table(name = "salary_tds_entry_audit")
public class SalaryTdsEntryAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entry_id", nullable = false)
    private SalaryTdsEntry entry;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 20)
    private SalaryTdsEntryAuditActionType actionType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_employee_id", nullable = false)
    private Employee actor;

    @Column(name = "actor_at", nullable = false)
    private Instant actorAt;

    @Column(name = "old_final_tds", precision = 12, scale = 2)
    private BigDecimal oldFinalTds;

    @Column(name = "new_final_tds", precision = 12, scale = 2)
    private BigDecimal newFinalTds;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "created_at")
    private Instant createdAt;

    protected SalaryTdsEntryAudit() {
    }

    public SalaryTdsEntryAudit(SalaryTdsEntry entry, SalaryTdsEntryAuditActionType actionType, Employee actor,
                                Instant actorAt, BigDecimal oldFinalTds, BigDecimal newFinalTds, String reason) {
        this.entry = entry;
        this.actionType = actionType;
        this.actor = actor;
        this.actorAt = actorAt;
        this.oldFinalTds = oldFinalTds;
        this.newFinalTds = newFinalTds;
        this.reason = reason;
    }

    public Long getId() {
        return id;
    }

    public SalaryTdsEntry getEntry() {
        return entry;
    }

    public SalaryTdsEntryAuditActionType getActionType() {
        return actionType;
    }

    public Employee getActor() {
        return actor;
    }

    public Instant getActorAt() {
        return actorAt;
    }

    public BigDecimal getOldFinalTds() {
        return oldFinalTds;
    }

    public BigDecimal getNewFinalTds() {
        return newFinalTds;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
