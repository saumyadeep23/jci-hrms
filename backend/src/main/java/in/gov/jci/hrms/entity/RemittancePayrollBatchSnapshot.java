package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * The frozen expected payable population for one {@link PayrollBatch} (plan §10) - captured once,
 * under {@code PayrollBatchRepository.lockForUpdate}, at the moment the first PAYROLL_NET item is
 * allocated against that batch. Immutable once written. The actual member records live in
 * {@code remittance_payroll_batch_snapshot_records} (managed via
 * {@code RemittancePayrollBatchSnapshotRepository}'s native insert/count queries, not a mapped
 * entity - a plain join table with no behaviour of its own).
 */
@Entity
@Table(name = "remittance_payroll_batch_snapshots")
public class RemittancePayrollBatchSnapshot {

    @Id
    @Column(name = "payroll_batch_id")
    private Long payrollBatchId;

    @Column(name = "frozen_at", insertable = false, updatable = false)
    private Instant frozenAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "frozen_by", updatable = false)
    private Employee frozenBy;

    @Column(name = "total_records", nullable = false, updatable = false)
    private int totalRecords;

    protected RemittancePayrollBatchSnapshot() {
    }

    public RemittancePayrollBatchSnapshot(Long payrollBatchId, Employee frozenBy, int totalRecords) {
        this.payrollBatchId = payrollBatchId;
        this.frozenBy = frozenBy;
        this.totalRecords = totalRecords;
    }

    public Long getPayrollBatchId() { return payrollBatchId; }
    public Instant getFrozenAt() { return frozenAt; }
    public Employee getFrozenBy() { return frozenBy; }
    public int getTotalRecords() { return totalRecords; }
}
