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

import java.time.Instant;

/**
 * A durable, atomically-claimed record of one calculate()/recalculate() invocation, independent of
 * whether it ultimately succeeds - see the migration's own header comment for the full rationale.
 * claim() inserts this row (INITIATED) and its recipients in one fast transaction, committed BEFORE
 * PayrollBatchComputationService.processBatch() ever runs; that method then completes this row
 * (status COMPLETED, completedAt) in the SAME transaction as the payroll data it produces - one
 * commit or none. A failure rolls that back and a separate REQUIRES_NEW call marks this row FAILED
 * so the batch isn't left permanently claimed.
 */
@Entity
@Table(name = "payroll_batch_calculation_attempts")
public class PayrollBatchCalculationAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payroll_batch_id", nullable = false)
    private PayrollBatch payrollBatch;

    @Column(name = "target_run_version", nullable = false)
    private int targetRunVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollBatchCalculationAttemptStatus status = PayrollBatchCalculationAttemptStatus.INITIATED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "initiated_by_employee_id")
    private Employee initiatedBy;

    @Column(name = "initiated_at", nullable = false)
    private Instant initiatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_status", nullable = false, length = 20)
    private PayrollTdsNotificationStatus notificationStatus = PayrollTdsNotificationStatus.QUEUED;

    @Column(name = "notification_dispatched_at")
    private Instant notificationDispatchedAt;

    protected PayrollBatchCalculationAttempt() {
    }

    public PayrollBatchCalculationAttempt(PayrollBatch payrollBatch, int targetRunVersion, Employee initiatedBy,
                                           Instant initiatedAt, String idempotencyKey) {
        this.payrollBatch = payrollBatch;
        this.targetRunVersion = targetRunVersion;
        this.initiatedBy = initiatedBy;
        this.initiatedAt = initiatedAt;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getId() {
        return id;
    }

    public PayrollBatch getPayrollBatch() {
        return payrollBatch;
    }

    public int getTargetRunVersion() {
        return targetRunVersion;
    }

    public PayrollBatchCalculationAttemptStatus getStatus() {
        return status;
    }

    public void setStatus(PayrollBatchCalculationAttemptStatus status) {
        this.status = status;
    }

    public Employee getInitiatedBy() {
        return initiatedBy;
    }

    public Instant getInitiatedAt() {
        return initiatedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public PayrollTdsNotificationStatus getNotificationStatus() {
        return notificationStatus;
    }

    public void setNotificationStatus(PayrollTdsNotificationStatus notificationStatus) {
        this.notificationStatus = notificationStatus;
    }

    public Instant getNotificationDispatchedAt() {
        return notificationDispatchedAt;
    }

    public void setNotificationDispatchedAt(Instant notificationDispatchedAt) {
        this.notificationDispatchedAt = notificationDispatchedAt;
    }

    public boolean isLive() {
        return status == PayrollBatchCalculationAttemptStatus.INITIATED || status == PayrollBatchCalculationAttemptStatus.RUNNING;
    }
}
