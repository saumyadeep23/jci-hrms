package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** One employee's share of an {@link ArrearBillBatch}'s sanctioned arrear order. */
@Entity
@Table(name = "arrear_bill_lines")
@EntityListeners(AuditableEntityListener.class)
public class ArrearBillLine implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false, updatable = false)
    private ArrearBillBatch batch;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false, updatable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "arrear_type", nullable = false, length = 40, updatable = false)
    private ArrearBillType arrearType;

    @Column(name = "source_order_ref", nullable = false, length = 100, updatable = false)
    private String sourceOrderRef;

    @Column(name = "gross_arrear_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal grossArrearAmount;

    @Column(name = "cpf_employer_contribution_arrear", nullable = false, precision = 14, scale = 2)
    private BigDecimal cpfEmployerContributionArrear = BigDecimal.ZERO;

    @Column(name = "nps_employer_contribution_arrear", nullable = false, precision = 14, scale = 2)
    private BigDecimal npsEmployerContributionArrear = BigDecimal.ZERO;

    @Column(name = "deductions_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal deductionsAmount = BigDecimal.ZERO;

    @Column(name = "net_payable_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal netPayableAmount;

    @Column(name = "payment_method", nullable = false, length = 30)
    private String paymentMethod = "BANK_TRANSFER";

    /** SALARY_BATCH only ever set for an ACTIVE employee - resolved once, at line entry, in ArrearBillService.addLine(). */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_channel", nullable = false, length = 30)
    private PaymentChannel paymentChannel = PaymentChannel.SUPPLEMENTARY_BILL;

    @Column(name = "claim_supplementary_bill_id")
    private Long claimSupplementaryBillId;

    /** Set only for the SALARY_BATCH channel, once PayrollBatchComputationService actually sweeps this line into a batch. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payroll_batch_id")
    private PayrollBatch payrollBatch;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected ArrearBillLine() {
    }

    public ArrearBillLine(ArrearBillBatch batch, Employee employee, BigDecimal grossArrearAmount,
                           BigDecimal cpfEmployerContributionArrear, BigDecimal npsEmployerContributionArrear,
                           BigDecimal deductionsAmount, String paymentMethod, PaymentChannel paymentChannel) {
        this.batch = batch;
        this.employee = employee;
        this.arrearType = batch.getArrearType();
        this.sourceOrderRef = batch.getSourceOrderRef();
        this.grossArrearAmount = grossArrearAmount;
        this.cpfEmployerContributionArrear = cpfEmployerContributionArrear == null ? BigDecimal.ZERO : cpfEmployerContributionArrear;
        this.npsEmployerContributionArrear = npsEmployerContributionArrear == null ? BigDecimal.ZERO : npsEmployerContributionArrear;
        this.deductionsAmount = deductionsAmount == null ? BigDecimal.ZERO : deductionsAmount;
        this.paymentMethod = paymentMethod == null || paymentMethod.isBlank() ? "BANK_TRANSFER" : paymentMethod;
        this.paymentChannel = paymentChannel == null ? PaymentChannel.SUPPLEMENTARY_BILL : paymentChannel;
        this.netPayableAmount = this.grossArrearAmount.subtract(this.deductionsAmount);
    }

    public Long getId() { return id; }
    public ArrearBillBatch getBatch() { return batch; }
    public Employee getEmployee() { return employee; }
    public ArrearBillType getArrearType() { return arrearType; }
    public String getSourceOrderRef() { return sourceOrderRef; }
    public BigDecimal getGrossArrearAmount() { return grossArrearAmount; }
    public BigDecimal getCpfEmployerContributionArrear() { return cpfEmployerContributionArrear; }
    public BigDecimal getNpsEmployerContributionArrear() { return npsEmployerContributionArrear; }
    public BigDecimal getDeductionsAmount() { return deductionsAmount; }
    public BigDecimal getNetPayableAmount() { return netPayableAmount; }
    public String getPaymentMethod() { return paymentMethod; }
    public PaymentChannel getPaymentChannel() { return paymentChannel; }
    public Long getClaimSupplementaryBillId() { return claimSupplementaryBillId; }
    public PayrollBatch getPayrollBatch() { return payrollBatch; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void linkClaimSupplementaryBill(Long id) { this.claimSupplementaryBillId = id; }
    public void setPayrollBatch(PayrollBatch payrollBatch) { this.payrollBatch = payrollBatch; }

    @Override
    public String auditEntityName() { return "ArrearBillLine"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("batchId", batch != null ? batch.getId() : null);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("arrearType", arrearType);
        snapshot.put("grossArrearAmount", grossArrearAmount);
        snapshot.put("netPayableAmount", netPayableAmount);
        snapshot.put("paymentChannel", paymentChannel);
        snapshot.put("claimSupplementaryBillId", claimSupplementaryBillId);
        return snapshot;
    }
}
