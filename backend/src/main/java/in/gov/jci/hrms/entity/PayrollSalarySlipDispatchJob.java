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
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/** One bulk salary-slip email dispatch run against a PayrollBatch (V243) - see PayrollSalarySlipDispatchService. */
@Entity
@Table(name = "payroll_salary_slip_dispatch_jobs")
public class PayrollSalarySlipDispatchJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private PayrollBatch batch;

    @Column(name = "job_type", nullable = false, length = 30)
    private String jobType = "SALARY_SLIP_BULK";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollSalarySlipDispatchStatus status = PayrollSalarySlipDispatchStatus.QUEUED;

    @Column(name = "total_recipients", nullable = false)
    private int totalRecipients;

    @Column(name = "sent_count", nullable = false)
    private int sentCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private Employee createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected PayrollSalarySlipDispatchJob() {
    }

    public PayrollSalarySlipDispatchJob(PayrollBatch batch, int totalRecipients, Employee createdBy) {
        this.batch = batch;
        this.totalRecipients = totalRecipients;
        this.createdBy = createdBy;
    }

    public Long getId() {
        return id;
    }

    public PayrollBatch getBatch() {
        return batch;
    }

    public String getJobType() {
        return jobType;
    }

    public PayrollSalarySlipDispatchStatus getStatus() {
        return status;
    }

    public void setStatus(PayrollSalarySlipDispatchStatus status) {
        this.status = status;
    }

    public int getTotalRecipients() {
        return totalRecipients;
    }

    public int getSentCount() {
        return sentCount;
    }

    public void setSentCount(int sentCount) {
        this.sentCount = sentCount;
    }

    public int getFailedCount() {
        return failedCount;
    }

    public void setFailedCount(int failedCount) {
        this.failedCount = failedCount;
    }

    public Employee getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }
}
