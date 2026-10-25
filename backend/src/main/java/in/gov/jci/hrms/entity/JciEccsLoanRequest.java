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
import java.time.LocalDate;

/**
 * An employee-submitted request for a new JCIECCS loan, a restructure, or a top-up - never executes the
 * underlying financial action itself. On approval, the reviewer's own call drives the existing
 * {@code JciEccsLoanService#createLoan}/{@code JciEccsRestructureService#restructure}/{@code #topUp}
 * (whichever {@link #requestType} applies), and {@link #resultingLoan} is stamped with what that call
 * produced - the request row itself never mutates {@code jcieccs_loan}/{@code jcieccs_loan_schedule}.
 * One PENDING request per (member, requestType, product-or-target-loan) is enforced by a partial unique
 * index (V252) rather than only this layer, so a concurrent duplicate submission is rejected at the DB.
 */
@Entity
@Table(name = "jcieccs_loan_request")
public class JciEccsLoanRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, length = 30, unique = true)
    private String requestNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private JciEccsMember member;

    /** Denormalized from member.employee for a cheap self-ownership check (mirrors JciEccsLoan's own
     * plain-Long createdBy/updatedBy convention rather than always traversing the member association). */
    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 20)
    private JciEccsLoanRequestType requestType;

    /** Set for {@link JciEccsLoanRequestType#NEW_LOAN} only. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private JciEccsLoanProduct product;

    /** Set for {@link JciEccsLoanRequestType#RESTRUCTURE}/{@link JciEccsLoanRequestType#TOPUP} only -
     * the existing ACTIVE loan this request proposes to change. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_loan_id")
    private JciEccsLoan targetLoan;

    /** Requested sanctioned amount (NEW_LOAN) or top-up amount (TOPUP). Null for RESTRUCTURE, which only
     * changes tenure. */
    @Column(name = "requested_amount", precision = 14, scale = 2)
    private BigDecimal requestedAmount;

    @Column(name = "requested_tenure_months")
    private Integer requestedTenureMonths;

    @Column(name = "reason", length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private JciEccsLoanRequestStatus status = JciEccsLoanRequestStatus.PENDING;

    /** Stamped on approval with whatever {@code createLoan}/{@code restructure}/{@code topUp} produced. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resulting_loan_id")
    private JciEccsLoan resultingLoan;

    @Column(name = "submitted_by_employee_id", nullable = false)
    private Long submittedByEmployeeId;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by_employee_id")
    private Long reviewedByEmployeeId;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", length = 1000)
    private String reviewRemarks;

    /** Sanction/disbursement date the reviewer applies at approval time (NEW_LOAN: both application-derived
     * sanction and disbursement; RESTRUCTURE/TOPUP: the existing services' own single effectiveDate). Null
     * until approved. */
    @Column(name = "effective_date")
    private LocalDate effectiveDate;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected JciEccsLoanRequest() {
    }

    public static JciEccsLoanRequest forNewLoan(String requestNo, JciEccsMember member, Long employeeId, JciEccsLoanProduct product,
                                                 BigDecimal requestedAmount, Integer requestedTenureMonths, String reason,
                                                 Long submittedByEmployeeId, Instant submittedAt) {
        JciEccsLoanRequest request = new JciEccsLoanRequest();
        request.requestNo = requestNo;
        request.member = member;
        request.employeeId = employeeId;
        request.requestType = JciEccsLoanRequestType.NEW_LOAN;
        request.product = product;
        request.requestedAmount = requestedAmount;
        request.requestedTenureMonths = requestedTenureMonths;
        request.reason = reason;
        request.submittedByEmployeeId = submittedByEmployeeId;
        request.submittedAt = submittedAt;
        return request;
    }

    public static JciEccsLoanRequest forRestructure(String requestNo, JciEccsMember member, Long employeeId, JciEccsLoan targetLoan,
                                                      Integer requestedTenureMonths, String reason, Long submittedByEmployeeId,
                                                      Instant submittedAt) {
        JciEccsLoanRequest request = new JciEccsLoanRequest();
        request.requestNo = requestNo;
        request.member = member;
        request.employeeId = employeeId;
        request.requestType = JciEccsLoanRequestType.RESTRUCTURE;
        request.targetLoan = targetLoan;
        request.requestedTenureMonths = requestedTenureMonths;
        request.reason = reason;
        request.submittedByEmployeeId = submittedByEmployeeId;
        request.submittedAt = submittedAt;
        return request;
    }

    public static JciEccsLoanRequest forTopUp(String requestNo, JciEccsMember member, Long employeeId, JciEccsLoan targetLoan,
                                               BigDecimal requestedAmount, Integer requestedTenureMonths, String reason,
                                               Long submittedByEmployeeId, Instant submittedAt) {
        JciEccsLoanRequest request = new JciEccsLoanRequest();
        request.requestNo = requestNo;
        request.member = member;
        request.employeeId = employeeId;
        request.requestType = JciEccsLoanRequestType.TOPUP;
        request.targetLoan = targetLoan;
        request.requestedAmount = requestedAmount;
        request.requestedTenureMonths = requestedTenureMonths;
        request.reason = reason;
        request.submittedByEmployeeId = submittedByEmployeeId;
        request.submittedAt = submittedAt;
        return request;
    }

    public Long getId() {
        return id;
    }

    public String getRequestNo() {
        return requestNo;
    }

    public JciEccsMember getMember() {
        return member;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public JciEccsLoanRequestType getRequestType() {
        return requestType;
    }

    public JciEccsLoanProduct getProduct() {
        return product;
    }

    public JciEccsLoan getTargetLoan() {
        return targetLoan;
    }

    public BigDecimal getRequestedAmount() {
        return requestedAmount;
    }

    public Integer getRequestedTenureMonths() {
        return requestedTenureMonths;
    }

    public String getReason() {
        return reason;
    }

    public JciEccsLoanRequestStatus getStatus() {
        return status;
    }

    public void setStatus(JciEccsLoanRequestStatus status) {
        this.status = status;
    }

    public JciEccsLoan getResultingLoan() {
        return resultingLoan;
    }

    public void setResultingLoan(JciEccsLoan resultingLoan) {
        this.resultingLoan = resultingLoan;
    }

    public Long getSubmittedByEmployeeId() {
        return submittedByEmployeeId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Long getReviewedByEmployeeId() {
        return reviewedByEmployeeId;
    }

    public void setReviewedByEmployeeId(Long reviewedByEmployeeId) {
        this.reviewedByEmployeeId = reviewedByEmployeeId;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getReviewRemarks() {
        return reviewRemarks;
    }

    public void setReviewRemarks(String reviewRemarks) {
        this.reviewRemarks = reviewRemarks;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
