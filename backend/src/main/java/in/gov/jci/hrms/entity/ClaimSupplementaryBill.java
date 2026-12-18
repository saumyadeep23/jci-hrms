package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Employee Claims &amp; Bill Workspace's generic supplementary-bill payment route for reimbursement
 * claims and arrears with no automated-payroll linkage (TA/DA, Medical, CEA correction, and the
 * Arrear Bill Ledger types - see {@link ArrearBillLine}). Mirrors {@link SupplementaryDisbursement}'s
 * proven shape (idempotent creation, payee verification, maker != authorizer, paid/failed/retry/
 * reversed) but is a standalone entity rather than a retrofit of that one, which hard-requires a
 * LeaveFinancialEvent - see V204's migration comment for why.
 */
@Entity
@Table(name = "claim_supplementary_bills")
@EntityListeners(AuditableEntityListener.class)
public class ClaimSupplementaryBill implements Auditable {
    @Column(name="parent_bill_id") private Long parentBillId;
    @Column(name="recipient_split",nullable=false) private boolean recipientSplit;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="payee_details",columnDefinition="jsonb") private String payeeDetails;
    public Long getParentBillId(){return parentBillId;}
    public void setParentBillId(Long value){parentBillId=value;}
    public boolean isRecipientSplit(){return recipientSplit;}
    public void setRecipientSplit(boolean value){recipientSplit=value;resetPayeeVerification();}
    public String getPayeeDetails(){return payeeDetails;}
    public void setPayeeDetails(String value){payeeDetails=value;resetPayeeVerification();}
    public void resetPayeeVerification(){payeeVerificationStatus="PENDING";payeeVerifiedBy=null;payeeVerifiedAt=null;}
    public boolean isDeceasedPayment(){return employee.getStatus()==EmployeeStatus.DECEASED || "DECEASED".equals(employmentStatusSnapshot);}

    public static final String TADA_REIMBURSEMENT = "TADA_REIMBURSEMENT";
    public static final String MEDICAL_REIMBURSEMENT = "MEDICAL_REIMBURSEMENT";
    public static final String CEA_REIMBURSEMENT = "CEA_REIMBURSEMENT";
    public static final String ARREAR_PAY_FIXATION = "ARREAR_PAY_FIXATION";
    public static final String ARREAR_PROMOTION = "ARREAR_PROMOTION";
    public static final String ARREAR_INCREMENT = "ARREAR_INCREMENT";
    public static final String ARREAR_PAY_REVISION = "ARREAR_PAY_REVISION";
    public static final String ARREAR_ATTENDANCE_LWP_CORRECTION = "ARREAR_ATTENDANCE_LWP_CORRECTION";
    public static final String ARREAR_CLAIM_CORRECTION_TOPUP = "ARREAR_CLAIM_CORRECTION_TOPUP";

    public enum Status { PENDING_AUTHORIZATION, AUTHORIZED, PAID, FAILED, REVERSED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "source_type", nullable = false, updatable = false, length = 40)
    private String sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @Column(name = "source_reference", updatable = false, length = 120)
    private String sourceReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", updatable = false)
    private Employee employee;

    @Column(name = "employment_status_snapshot", nullable = false, updatable = false, length = 30)
    private String employmentStatusSnapshot;

    @Column(nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "payee_verification_status", nullable = false, length = 20)
    private String payeeVerificationStatus = "PENDING";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payee_verified_by")
    private Employee payeeVerifiedBy;

    @Column(name = "payee_verified_at")
    private Instant payeeVerifiedAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "maker_employee_id", updatable = false)
    private Employee maker;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "authorizer_employee_id")
    private Employee authorizer;

    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Status status = Status.PENDING_AUTHORIZATION;

    @Column(name = "payment_reference", length = 120)
    private String paymentReference;

    @Column(name = "payment_date")
    private LocalDate paymentDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "paid_by")
    private Employee paidBy;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "correction_reference", length = 500)
    private String correctionReference;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected ClaimSupplementaryBill() {
    }

    public ClaimSupplementaryBill(String idempotencyKey, String sourceType, Long sourceId, String sourceReference,
                                   Employee payee, BigDecimal amount, Employee maker) {
        this.idempotencyKey = idempotencyKey;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.sourceReference = sourceReference;
        this.employee = payee;
        this.employmentStatusSnapshot = payee.getStatus().name();
        this.amount = amount;
        this.maker = maker;
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getSourceType() { return sourceType; }
    public Long getSourceId() { return sourceId; }
    public String getSourceReference() { return sourceReference; }
    public Employee getEmployee() { return employee; }
    public String getEmploymentStatusSnapshot() { return employmentStatusSnapshot; }
    public BigDecimal getAmount() { return amount; }
    public boolean isPayeeVerified() { return "VERIFIED".equals(payeeVerificationStatus); }
    public Employee getMaker() { return maker; }
    public Employee getPaymentPreparer() { return payeeVerifiedBy==null?maker:payeeVerifiedBy; }
    public Employee getAuthorizer() { return authorizer; }
    public Status getStatus() { return status; }
    public String getPaymentReference() { return paymentReference; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public String getFailureReason() { return failureReason; }
    public int getAttemptCount() { return attemptCount; }
    public String getCorrectionReference() { return correctionReference; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void verifyPayee(Employee by) {
        this.payeeVerificationStatus = "VERIFIED";
        this.payeeVerifiedBy = by;
        this.payeeVerifiedAt = Instant.now();
    }

    public void authorize(Employee by) {
        this.authorizer = by;
        this.authorizedAt = Instant.now();
        this.status = Status.AUTHORIZED;
        this.failureReason = null;
    }

    public void paid(Employee by, String reference, LocalDate date) {
        this.paidBy = by;
        this.paymentReference = reference;
        this.paymentDate = date;
        this.status = Status.PAID;
        this.attemptCount++;
    }

    public void failed(String reason) {
        this.failureReason = reason;
        this.status = Status.FAILED;
        this.attemptCount++;
    }

    public void reverse(String correctionReference) {
        this.correctionReference = correctionReference;
        this.status = Status.REVERSED;
    }

    @Override
    public String auditEntityName() { return "ClaimSupplementaryBill"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceType", sourceType);
        snapshot.put("sourceId", sourceId);
        snapshot.put("employeeId", employee != null ? employee.getId() : null);
        snapshot.put("amount", amount);
        snapshot.put("status", status);
        snapshot.put("payeeVerificationStatus", payeeVerificationStatus);
        snapshot.put("paymentReference", paymentReference);
        return snapshot;
    }
}
