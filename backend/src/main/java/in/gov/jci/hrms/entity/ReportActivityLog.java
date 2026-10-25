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

/**
 * One persisted record of a report/distribution action - salary-slip downloads (single or bulk
 * dispatch), salary-register exports, and the statutory schedule reports (V244, Payroll Workspace
 * enterprise-readiness pass). Metadata only - never stores the PDF/XLSX/CSV bytes themselves, only
 * what was generated, for whom/what scope, by whom, and whether it succeeded. See ReportActivityType
 * for the reportType string constants and ReportActivityLogService for the only writer.
 */
@Entity
@Table(name = "report_activity_log")
public class ReportActivityLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "report_type", nullable = false, length = 50)
    private String reportType;

    @Column(name = "financial_year", length = 10)
    private String financialYear;

    @Column(name = "payroll_month")
    private Integer payrollMonth;

    @Column(name = "payroll_year")
    private Integer payrollYear;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id")
    private PayrollBatch batch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "regional_office_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_employee_id")
    private Employee actorEmployee;

    @CreationTimestamp
    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 10)
    private ReportActivityOutcome outcome;

    @Column(name = "output_reference", length = 255)
    private String outputReference;

    @Column(name = "failure_detail", columnDefinition = "TEXT")
    private String failureDetail;

    protected ReportActivityLog() {
    }

    public ReportActivityLog(String reportType, String financialYear, Integer payrollMonth, Integer payrollYear,
                              PayrollBatch batch, RegionalOffice regionalOffice, Employee actorEmployee,
                              ReportActivityOutcome outcome, String outputReference, String failureDetail) {
        this.reportType = reportType;
        this.financialYear = financialYear;
        this.payrollMonth = payrollMonth;
        this.payrollYear = payrollYear;
        this.batch = batch;
        this.regionalOffice = regionalOffice;
        this.actorEmployee = actorEmployee;
        this.outcome = outcome;
        this.outputReference = outputReference;
        this.failureDetail = failureDetail;
    }

    public Long getId() {
        return id;
    }

    public String getReportType() {
        return reportType;
    }

    public String getFinancialYear() {
        return financialYear;
    }

    public Integer getPayrollMonth() {
        return payrollMonth;
    }

    public Integer getPayrollYear() {
        return payrollYear;
    }

    public PayrollBatch getBatch() {
        return batch;
    }

    public RegionalOffice getRegionalOffice() {
        return regionalOffice;
    }

    public Employee getActorEmployee() {
        return actorEmployee;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public ReportActivityOutcome getOutcome() {
        return outcome;
    }

    public String getOutputReference() {
        return outputReference;
    }

    public String getFailureDetail() {
        return failureDetail;
    }
}
