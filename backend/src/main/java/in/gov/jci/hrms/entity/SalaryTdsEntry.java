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
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A Salary TDS Review entry - created only when a human Maker acts (prepare / confirm-unchanged),
 * never auto-created by PayrollBatchComputationService (see {@link PayrollMonthlyTdsComputation} for
 * the engine's own automatic snapshot). One row per (payrollBatch, employee, batchRunVersion):
 * {@code calculatedTds} is sourced from {@code PayrollMonthlyTdsComputation.engineCalculatedAmount}
 * and is NEVER overwritten again by anything, including approval's Head-40 write-back - it stays the
 * original engine output for audit/comparison by construction. {@code finalTds} is what approve()
 * writes back into Head 40 / record / batch totals, unconditionally.
 */
@Entity
@Table(name = "salary_tds_entries")
public class SalaryTdsEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payroll_batch_id", nullable = false)
    private PayrollBatch payrollBatch;

    @Column(name = "batch_run_version", nullable = false)
    private int batchRunVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "financial_year", nullable = false, length = 10)
    private String financialYear;

    @Column(name = "payroll_month", nullable = false)
    private int payrollMonth;

    @Column(name = "payroll_year", nullable = false)
    private int payrollYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "regime", nullable = false, length = 10)
    private TaxRegimeType regime;

    @Column(name = "is_default_regime", nullable = false)
    private boolean defaultRegime;

    @Column(name = "calculated_tds", nullable = false, precision = 12, scale = 2)
    private BigDecimal calculatedTds;

    @Column(name = "final_tds", nullable = false, precision = 12, scale = 2)
    private BigDecimal finalTds;

    @Column(name = "adjustment_reason", length = 500)
    private String adjustmentReason;

    @Column(name = "cumulative_gross_ytd", precision = 14, scale = 2)
    private BigDecimal cumulativeGrossYtd;

    @Column(name = "cumulative_tds_ytd", precision = 14, scale = 2)
    private BigDecimal cumulativeTdsYtd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SalaryTdsEntryStatus status = SalaryTdsEntryStatus.PREPARED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prepared_by_employee_id", nullable = false)
    private Employee preparedBy;

    @Column(name = "prepared_at", nullable = false)
    private Instant preparedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by_employee_id")
    private Employee approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected SalaryTdsEntry() {
    }

    public SalaryTdsEntry(PayrollBatch payrollBatch, int batchRunVersion, Employee employee, String financialYear,
                           int payrollMonth, int payrollYear, TaxRegimeType regime, boolean defaultRegime,
                           BigDecimal calculatedTds, BigDecimal finalTds, String adjustmentReason,
                           BigDecimal cumulativeGrossYtd, BigDecimal cumulativeTdsYtd,
                           Employee preparedBy, Instant preparedAt) {
        this.payrollBatch = payrollBatch;
        this.batchRunVersion = batchRunVersion;
        this.employee = employee;
        this.financialYear = financialYear;
        this.payrollMonth = payrollMonth;
        this.payrollYear = payrollYear;
        this.regime = regime;
        this.defaultRegime = defaultRegime;
        this.calculatedTds = calculatedTds;
        this.finalTds = finalTds;
        this.adjustmentReason = adjustmentReason;
        this.cumulativeGrossYtd = cumulativeGrossYtd;
        this.cumulativeTdsYtd = cumulativeTdsYtd;
        this.preparedBy = preparedBy;
        this.preparedAt = preparedAt;
    }

    public Long getId() {
        return id;
    }

    public PayrollBatch getPayrollBatch() {
        return payrollBatch;
    }

    public int getBatchRunVersion() {
        return batchRunVersion;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getFinancialYear() {
        return financialYear;
    }

    public int getPayrollMonth() {
        return payrollMonth;
    }

    public int getPayrollYear() {
        return payrollYear;
    }

    public TaxRegimeType getRegime() {
        return regime;
    }

    public boolean isDefaultRegime() {
        return defaultRegime;
    }

    public BigDecimal getCalculatedTds() {
        return calculatedTds;
    }

    public BigDecimal getFinalTds() {
        return finalTds;
    }

    /** Re-preparation of a REOPENED (PREPARED) entry - never touches calculatedTds. */
    public void setFinalTds(BigDecimal finalTds) {
        this.finalTds = finalTds;
    }

    public String getAdjustmentReason() {
        return adjustmentReason;
    }

    public void setAdjustmentReason(String adjustmentReason) {
        this.adjustmentReason = adjustmentReason;
    }

    public BigDecimal getCumulativeGrossYtd() {
        return cumulativeGrossYtd;
    }

    public BigDecimal getCumulativeTdsYtd() {
        return cumulativeTdsYtd;
    }

    public SalaryTdsEntryStatus getStatus() {
        return status;
    }

    public void setStatus(SalaryTdsEntryStatus status) {
        this.status = status;
    }

    public Employee getPreparedBy() {
        return preparedBy;
    }

    public void setPreparedBy(Employee preparedBy) {
        this.preparedBy = preparedBy;
    }

    public Instant getPreparedAt() {
        return preparedAt;
    }

    public void setPreparedAt(Instant preparedAt) {
        this.preparedAt = preparedAt;
    }

    public Employee getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(Employee approvedBy) {
        this.approvedBy = approvedBy;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
