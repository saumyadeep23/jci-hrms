package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Payroll Computation Engine's monthly batch - a distinct, newer concept from the pre-existing
 * PayrollRun/payroll_runs (cycle_year/cycle_month, DRAFT/COMPUTED/FINALIZED, feeds leave-encashment
 * arrears/loan repayments/payslips). payroll_batches is the batch-and-line-item schema
 * PayrollComputationService.processBatch() computes into (payroll_monthly_records +
 * payroll_monthly_head_items), with its own HR-finalize/Finance-approve workflow - the two are not
 * merged here since PayrollRun already has real, separate integrations this migration doesn't touch.
 */
@Entity
@Table(name = "payroll_batches")
@EntityListeners(AuditableEntityListener.class)
public class PayrollBatch implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_no", nullable = false, length = 50)
    private String batchNo;

    @Column(name = "sal_month", nullable = false)
    private int salMonth;

    @Column(name = "sal_year", nullable = false)
    private int salYear;

    @Column(name = "financial_year", nullable = false, length = 10)
    private String financialYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PayrollBatchStatus status = PayrollBatchStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "batch_type", nullable = false, length = 20)
    private PayrollBatchType batchType = PayrollBatchType.REGULAR;

    @Column(name = "pay_date")
    private java.time.LocalDate payDate;

    @Column(name = "total_employees", nullable = false)
    private int totalEmployees;

    @Column(name = "total_gross", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalGross = BigDecimal.ZERO;

    @Column(name = "total_deductions", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalDeductions = BigDecimal.ZERO;

    @Column(name = "total_net", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalNet = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hr_finalized_by")
    private Employee hrFinalizedBy;

    @Column(name = "hr_finalized_at")
    private Instant hrFinalizedAt;

    @Column(name = "hr_remarks", columnDefinition = "TEXT")
    private String hrRemarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finance_approved_by")
    private Employee financeApprovedBy;

    @Column(name = "finance_approved_at")
    private Instant financeApprovedAt;

    @Column(name = "finance_remarks", columnDefinition = "TEXT")
    private String financeRemarks;

    @Column(name = "voucher_ref_no", length = 50)
    private String voucherRefNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "disbursed_by")
    private Employee disbursedBy;

    @Column(name = "disbursed_at")
    private Instant disbursedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private PayrollBatchPaymentStatus paymentStatus = PayrollBatchPaymentStatus.PENDING;

    @Column(name = "historical_import_id")
    private Long historicalImportId;

    /**
     * Bumped only when PayrollBatchComputationService.processBatch() successfully completes a
     * RECOMPUTE of an already-CALCULATED batch (a genuine, confirmed rerun) - see
     * PayrollBatchCalculationAttempt.targetRunVersion. Every SalaryTdsEntry is pinned to the
     * run_version it was prepared against, so a rerun invalidates prior approvals simply by
     * changing which run_version counts as current - nothing is deleted or flagged stale.
     */
    @Column(name = "run_version", nullable = false)
    private int runVersion = 1;

    /**
     * Coordinates every batch-total-mutating operation (calculation-attempt claim, processBatch,
     * SalaryTdsEntry prepare/approve/reopen, finalizeBatch, and the legacy TdsService override
     * guard) through one lock - see PayrollBatchRepository's PESSIMISTIC_WRITE fetch-for-update
     * method, which every one of those acquires first.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected PayrollBatch() {
    }

    public PayrollBatch(String batchNo, int salMonth, int salYear, String financialYear) {
        this.batchNo = batchNo;
        this.salMonth = salMonth;
        this.salYear = salYear;
        this.financialYear = financialYear;
    }

    public Long getId() {
        return id;
    }

    public String getBatchNo() {
        return batchNo;
    }

    public int getSalMonth() {
        return salMonth;
    }

    public int getSalYear() {
        return salYear;
    }

    public String getFinancialYear() {
        return financialYear;
    }

    public PayrollBatchStatus getStatus() {
        return status;
    }

    public void setStatus(PayrollBatchStatus status) {
        this.status = status;
    }

    public PayrollBatchType getBatchType() {
        return batchType;
    }

    public void setBatchType(PayrollBatchType batchType) {
        this.batchType = batchType;
    }

    public java.time.LocalDate getPayDate() {
        return payDate;
    }

    public void setPayDate(java.time.LocalDate payDate) {
        this.payDate = payDate;
    }

    public int getTotalEmployees() {
        return totalEmployees;
    }

    public void setTotalEmployees(int totalEmployees) {
        this.totalEmployees = totalEmployees;
    }

    public BigDecimal getTotalGross() {
        return totalGross;
    }

    public void setTotalGross(BigDecimal totalGross) {
        this.totalGross = totalGross;
    }

    public BigDecimal getTotalDeductions() {
        return totalDeductions;
    }

    public void setTotalDeductions(BigDecimal totalDeductions) {
        this.totalDeductions = totalDeductions;
    }

    public BigDecimal getTotalNet() {
        return totalNet;
    }

    public void setTotalNet(BigDecimal totalNet) {
        this.totalNet = totalNet;
    }

    public Employee getHrFinalizedBy() {
        return hrFinalizedBy;
    }

    public void setHrFinalizedBy(Employee hrFinalizedBy) {
        this.hrFinalizedBy = hrFinalizedBy;
    }

    public Instant getHrFinalizedAt() {
        return hrFinalizedAt;
    }

    public void setHrFinalizedAt(Instant hrFinalizedAt) {
        this.hrFinalizedAt = hrFinalizedAt;
    }

    public String getHrRemarks() {
        return hrRemarks;
    }

    public void setHrRemarks(String hrRemarks) { this.hrRemarks = hrRemarks; }

    public Employee getFinanceApprovedBy() {
        return financeApprovedBy;
    }

    public Instant getFinanceApprovedAt() {
        return financeApprovedAt;
    }

    public String getFinanceRemarks() {
        return financeRemarks;
    }

    public String getVoucherRefNo() {
        return voucherRefNo;
    }

    public void setVoucherRefNo(String voucherRefNo) {
        this.voucherRefNo = voucherRefNo;
    }

    public void setFinanceApprovedBy(Employee financeApprovedBy) {
        this.financeApprovedBy = financeApprovedBy;
    }

    public void setFinanceApprovedAt(Instant financeApprovedAt) {
        this.financeApprovedAt = financeApprovedAt;
    }

    public void setFinanceRemarks(String financeRemarks) {
        this.financeRemarks = financeRemarks;
    }

    public Employee getDisbursedBy() {
        return disbursedBy;
    }

    public void setDisbursedBy(Employee disbursedBy) {
        this.disbursedBy = disbursedBy;
    }

    public Instant getDisbursedAt() {
        return disbursedAt;
    }

    public void setDisbursedAt(Instant disbursedAt) {
        this.disbursedAt = disbursedAt;
    }

    public PayrollBatchPaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PayrollBatchPaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /** Origin of the salary figures; approval and payment are tracked independently. */
    public boolean isHistoricalImport() {
        return historicalImportId != null;
    }

    public int getRunVersion() {
        return runVersion;
    }

    public void setRunVersion(int runVersion) {
        this.runVersion = runVersion;
    }

    public long getVersion() {
        return version;
    }

    @Override
    public String auditEntityName() {
        return "PayrollBatch";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("batchNo", batchNo);
        snapshot.put("status", status);
        snapshot.put("totalEmployees", totalEmployees);
        snapshot.put("totalGross", totalGross);
        snapshot.put("totalNet", totalNet);
        snapshot.put("historicalImportId", historicalImportId);
        snapshot.put("hrFinalizedBy", hrFinalizedBy == null ? null : hrFinalizedBy.getId());
        snapshot.put("hrFinalizedAt", hrFinalizedAt);
        snapshot.put("hrRemarks", hrRemarks);
        return snapshot;
    }
}
