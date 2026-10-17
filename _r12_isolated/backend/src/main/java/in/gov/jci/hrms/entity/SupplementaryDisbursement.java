package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Payment route for approved leave liabilities of non-active payees / terminal leave settlements. Wraps one leave_financial_event; no leave, status or payroll effect. */
@Entity @Table(name = "supplementary_disbursements")
public class SupplementaryDisbursement {
    public static final String IN_SERVICE_ORIGINAL = "IN_SERVICE_EL_ENCASHMENT", IN_SERVICE_ARREAR = "IN_SERVICE_EL_ENCASHMENT_ARREAR",
            TERMINAL_SETTLEMENT = "TERMINAL_LEAVE_SETTLEMENT", TERMINAL_ARREAR = "TERMINAL_LEAVE_ARREAR";
    public enum Status { PENDING_AUTHORIZATION, AUTHORIZED, PAID, FAILED, REVERSED, CANCELLED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "idempotency_key", nullable = false, updatable = false) private String idempotencyKey;
    @Column(name = "source_type", nullable = false, updatable = false) private String sourceType;
    @Column(name = "source_id", nullable = false, updatable = false) private Long sourceId;
    @Column(name = "source_reference", updatable = false) private String sourceReference;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "leave_financial_event_id", updatable = false) private LeaveFinancialEvent event;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", updatable = false) private Employee employee;
    @Column(name = "employment_status_snapshot", nullable = false, updatable = false) private String employmentStatusSnapshot;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Column(name = "payee_verification_status", nullable = false) private String payeeVerificationStatus = "PENDING";
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "payee_verified_by") private Employee payeeVerifiedBy;
    @Column(name = "payee_verified_at") private Instant payeeVerifiedAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "maker_employee_id", updatable = false) private Employee maker;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "authorizer_employee_id") private Employee authorizer;
    @Column(name = "authorized_at") private Instant authorizedAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status = Status.PENDING_AUTHORIZATION;
    @Column(name = "payment_reference") private String paymentReference;
    @Column(name = "payment_date") private LocalDate paymentDate;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "paid_by") private Employee paidBy;
    @Column(name = "failure_reason") private String failureReason;
    @Column(name = "attempt_count", nullable = false) private int attemptCount;
    @Column(name = "correction_reference") private String correctionReference;
    @Column(name = "service_book_entry_id") private Long serviceBookEntryId;
    @Column(name = "created_at", insertable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", insertable = false, updatable = false) private Instant updatedAt;

    protected SupplementaryDisbursement() {}
    public SupplementaryDisbursement(String key, String sourceType, Long sourceId, String sourceReference, LeaveFinancialEvent event, Employee payee, BigDecimal amount, Employee maker, boolean payeeVerified) {
        this.idempotencyKey = key; this.sourceType = sourceType; this.sourceId = sourceId; this.sourceReference = sourceReference; this.event = event; this.employee = payee;
        this.employmentStatusSnapshot = payee.getStatus().name(); this.amount = amount; this.maker = maker;
        if (payeeVerified) { this.payeeVerificationStatus = "VERIFIED"; this.payeeVerifiedBy = maker; this.payeeVerifiedAt = Instant.now(); }
    }
    public String getSourceReference() { return sourceReference; }
    public Long getId() { return id; } public String getIdempotencyKey() { return idempotencyKey; } public String getSourceType() { return sourceType; } public Long getSourceId() { return sourceId; }
    public LeaveFinancialEvent getEvent() { return event; } public Employee getEmployee() { return employee; } public BigDecimal getAmount() { return amount; }
    public Status getStatus() { return status; } public Employee getMaker() { return maker; } public Employee getAuthorizer() { return authorizer; }
    public String getPaymentReference() { return paymentReference; } public boolean isPayeeVerified() { return "VERIFIED".equals(payeeVerificationStatus); }
    public String getEmploymentStatusSnapshot() { return employmentStatusSnapshot; } public int getAttemptCount() { return attemptCount; }
    public void verifyPayee(Employee by) { payeeVerificationStatus = "VERIFIED"; payeeVerifiedBy = by; payeeVerifiedAt = Instant.now(); }
    public void authorize(Employee by) { authorizer = by; authorizedAt = Instant.now(); status = Status.AUTHORIZED; failureReason = null; }
    public void paid(Employee by, String reference, LocalDate date) { paidBy = by; paymentReference = reference; paymentDate = date; status = Status.PAID; attemptCount++; }
    public void failed(String reason) { failureReason = reason; status = Status.FAILED; attemptCount++; }
    public void reverse(String correction) { correctionReference = correction; status = Status.REVERSED; }
    public void linkServiceBook(Long id) { this.serviceBookEntryId = id; }
}
