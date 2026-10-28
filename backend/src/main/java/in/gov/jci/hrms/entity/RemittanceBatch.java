package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Payments &amp; Remittance Workspace's payment batch - groups one or more {@link RemittanceItem}s for
 * one maker-prepared, independently-checker-authorized payment run. Mixed sources (PAYROLL_NET,
 * CLAIM_SUPPLEMENTARY_BILL, LEAVE_SUPPLEMENTARY_DISBURSEMENT, TERMINAL_SETTLEMENT_BENEFICIARY) are
 * allowed within one batch as long as every item resolves to this same {@code office}.
 */
@Entity
@Table(name = "remittance_batches")
@EntityListeners(AuditableEntityListener.class)
public class RemittanceBatch implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_no", nullable = false, length = 50)
    private String batchNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "office_id")
    private RegionalOffice office;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20)
    private RemittancePaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RemittanceBatchStatus status = RemittanceBatchStatus.DRAFT;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "maker_employee_id", updatable = false)
    private Employee maker;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "authorizer_employee_id")
    private Employee authorizer;

    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @Column(name = "return_reason", columnDefinition = "TEXT")
    private String returnReason;

    @Column(name = "bank_advice_reference", length = 120)
    private String bankAdviceReference;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bank_submitted_by")
    private Employee bankSubmittedBy;

    @Column(name = "bank_submitted_at")
    private Instant bankSubmittedAt;

    @Column(name = "total_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected RemittanceBatch() {
    }

    public RemittanceBatch(String batchNo, RegionalOffice office, RemittancePaymentMethod paymentMethod, Employee maker) {
        this.batchNo = batchNo;
        this.office = office;
        this.paymentMethod = paymentMethod;
        this.maker = maker;
    }

    public Long getId() { return id; }
    public String getBatchNo() { return batchNo; }
    public RegionalOffice getOffice() { return office; }
    public RemittancePaymentMethod getPaymentMethod() { return paymentMethod; }
    public RemittanceBatchStatus getStatus() { return status; }
    public void setStatus(RemittanceBatchStatus status) { this.status = status; }
    public Employee getMaker() { return maker; }
    public Employee getAuthorizer() { return authorizer; }
    public Instant getAuthorizedAt() { return authorizedAt; }
    public String getReturnReason() { return returnReason; }
    public String getBankAdviceReference() { return bankAdviceReference; }
    public Employee getBankSubmittedBy() { return bankSubmittedBy; }
    public Instant getBankSubmittedAt() { return bankSubmittedAt; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public long getVersion() { return version; }

    public void submitForAuthorization() {
        this.status = RemittanceBatchStatus.SUBMITTED_FOR_AUTHORIZATION;
    }

    public void authorize(Employee by) {
        this.authorizer = by;
        this.authorizedAt = Instant.now();
        this.status = RemittanceBatchStatus.AUTHORIZED;
        this.returnReason = null;
    }

    public void returnToDraft(String reason) {
        this.status = RemittanceBatchStatus.RETURNED;
        this.returnReason = reason;
    }

    public void recordBankSubmission(Employee by, String adviceReference) {
        this.bankSubmittedBy = by;
        this.bankSubmittedAt = Instant.now();
        this.bankAdviceReference = adviceReference;
        this.status = RemittanceBatchStatus.BANK_SUBMITTED;
    }

    public void completeAs(RemittanceBatchStatus completionStatus) {
        this.status = completionStatus;
    }

    @Override
    public String auditEntityName() { return "RemittanceBatch"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("batchNo", batchNo);
        snapshot.put("officeId", office != null ? office.getId() : null);
        snapshot.put("paymentMethod", paymentMethod);
        snapshot.put("status", status);
        snapshot.put("totalAmount", totalAmount);
        return snapshot;
    }
}
