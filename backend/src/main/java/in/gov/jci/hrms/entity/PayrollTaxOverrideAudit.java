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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One immutable CREATE/REPLACE/CANCEL action against payroll_tax_overrides, for one employee/month
 * (V245) - see PayrollTaxOverrideAuditActionType. oldAmount is null for a CREATE (nothing existed
 * before); newAmount is null for a CANCEL (nothing remains after). Written only by TdsService,
 * always in the same transaction as the corresponding payroll_tax_overrides write, and never
 * updated or deleted once inserted - there is deliberately no setter on this class beyond the
 * constructor.
 */
@Entity
@Table(name = "payroll_tax_override_audit")
public class PayrollTaxOverrideAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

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
    @Column(name = "action_type", nullable = false, length = 20)
    private PayrollTaxOverrideAuditActionType actionType;

    @Column(name = "old_amount", precision = 12, scale = 2)
    private BigDecimal oldAmount;

    @Column(name = "new_amount", precision = 12, scale = 2)
    private BigDecimal newAmount;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "actor", nullable = false, length = 100)
    private String actor;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PayrollTaxOverrideAudit() {
    }

    public PayrollTaxOverrideAudit(Employee employee, String financialYear, int payrollMonth, int payrollYear,
                                    PayrollTaxOverrideAuditActionType actionType, BigDecimal oldAmount, BigDecimal newAmount,
                                    String reason, String actor) {
        this.employee = employee;
        this.financialYear = financialYear;
        this.payrollMonth = payrollMonth;
        this.payrollYear = payrollYear;
        this.actionType = actionType;
        this.oldAmount = oldAmount;
        this.newAmount = newAmount;
        this.reason = reason;
        this.actor = actor;
    }

    public Long getId() {
        return id;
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

    public PayrollTaxOverrideAuditActionType getActionType() {
        return actionType;
    }

    public BigDecimal getOldAmount() {
        return oldAmount;
    }

    public BigDecimal getNewAmount() {
        return newAmount;
    }

    public String getReason() {
        return reason;
    }

    public String getActor() {
        return actor;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
