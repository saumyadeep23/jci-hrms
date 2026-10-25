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

/**
 * The durable, override-free snapshot of what PayrollTdsEngine actually computed for one employee
 * on one batch run - written automatically inside PayrollBatchComputationService.processBatch() at
 * its two computeMonthlyTds() call sites, the only place PayrollTdsEngine.TdsResult's two amounts
 * both exist. PayrollTdsEngine reads payroll_tax_overrides and returns it as finalAmount(), which is
 * what processBatch() posts to Head 40 - NOT calculatedAmount(), which is otherwise never persisted.
 * SalaryTdsEntry.calculatedTds is sourced from {@link #engineCalculatedAmount}, never from Head 40 or
 * payroll_tax_overrides directly.
 */
@Entity
@Table(name = "payroll_monthly_tds_computations")
public class PayrollMonthlyTdsComputation {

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

    @Column(name = "engine_calculated_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal engineCalculatedAmount;

    @Column(name = "posted_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal postedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "regime", nullable = false, length = 10)
    private TaxRegimeType regime;

    @Column(name = "is_default_regime", nullable = false)
    private boolean defaultRegime;

    @Column(name = "projected_annual_gross", precision = 14, scale = 2)
    private BigDecimal projectedAnnualGross;

    @Column(name = "projected_annual_tax", precision = 14, scale = 2)
    private BigDecimal projectedAnnualTax;

    @Column(name = "created_at")
    private Instant createdAt;

    protected PayrollMonthlyTdsComputation() {
    }

    public PayrollMonthlyTdsComputation(PayrollBatch payrollBatch, int batchRunVersion, Employee employee,
                                         String financialYear, int payrollMonth, int payrollYear,
                                         BigDecimal engineCalculatedAmount, BigDecimal postedAmount,
                                         TaxRegimeType regime, boolean defaultRegime,
                                         BigDecimal projectedAnnualGross, BigDecimal projectedAnnualTax) {
        this.payrollBatch = payrollBatch;
        this.batchRunVersion = batchRunVersion;
        this.employee = employee;
        this.financialYear = financialYear;
        this.payrollMonth = payrollMonth;
        this.payrollYear = payrollYear;
        this.engineCalculatedAmount = engineCalculatedAmount;
        this.postedAmount = postedAmount;
        this.regime = regime;
        this.defaultRegime = defaultRegime;
        this.projectedAnnualGross = projectedAnnualGross;
        this.projectedAnnualTax = projectedAnnualTax;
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

    public BigDecimal getEngineCalculatedAmount() {
        return engineCalculatedAmount;
    }

    public BigDecimal getPostedAmount() {
        return postedAmount;
    }

    public TaxRegimeType getRegime() {
        return regime;
    }

    public boolean isDefaultRegime() {
        return defaultRegime;
    }

    public BigDecimal getProjectedAnnualGross() {
        return projectedAnnualGross;
    }

    public BigDecimal getProjectedAnnualTax() {
        return projectedAnnualTax;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
