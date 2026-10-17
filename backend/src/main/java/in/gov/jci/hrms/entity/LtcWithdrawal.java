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

import java.time.Instant;

/**
 * LTC-7 withdrawal request entity.
 *
 * <p>One row per withdrawal attempt. Pre-sanction withdrawals are auto-approved
 * (status immediately APPROVED). Post-sanction withdrawals start PENDING_APPROVAL
 * and require HR review.
 *
 * <p>The linked sanction record is NEVER deleted or modified — it remains as the
 * immutable history of what was sanctioned.
 */
@Entity
@Table(name = "ltc_withdrawals")
public class LtcWithdrawal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "withdrawal_ref", length = 60)
    private String withdrawalRef;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private LtcApplication application;

    @Column(name = "employee_code", nullable = false, length = 20)
    private String employeeCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sanction_id")
    private LtcSanctionLedger sanction;

    @Column(name = "is_post_sanction", nullable = false)
    private boolean postSanction = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private LtcWithdrawalStatus status = LtcWithdrawalStatus.PENDING_APPROVAL;

    @Column(name = "withdrawal_reason", nullable = false)
    private String withdrawalReason;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt = Instant.now();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requested_by_employee_id", nullable = false)
    private Employee requestedByEmployee;

    @Column(name = "requested_by_employee_code", nullable = false, length = 20)
    private String requestedByEmployeeCode;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_employee_id")
    private Employee reviewedByEmployee;

    @Column(name = "reviewed_by_employee_code", length = 20)
    private String reviewedByEmployeeCode;

    @Column(name = "review_remarks")
    private String reviewRemarks;

    @Column(name = "entitlement_restored", nullable = false)
    private boolean entitlementRestored = false;

    @Column(name = "downstream_block_reason")
    private String downstreamBlockReason;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public LtcWithdrawal() {}

    public Long getId() { return id; }

    public String getWithdrawalRef() { return withdrawalRef; }
    public void setWithdrawalRef(String withdrawalRef) { this.withdrawalRef = withdrawalRef; }

    public LtcApplication getApplication() { return application; }
    public void setApplication(LtcApplication application) { this.application = application; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public LtcSanctionLedger getSanction() { return sanction; }
    public void setSanction(LtcSanctionLedger sanction) { this.sanction = sanction; }

    public boolean isPostSanction() { return postSanction; }
    public void setPostSanction(boolean postSanction) { this.postSanction = postSanction; }

    public LtcWithdrawalStatus getStatus() { return status; }
    public void setStatus(LtcWithdrawalStatus status) { this.status = status; }

    public String getWithdrawalReason() { return withdrawalReason; }
    public void setWithdrawalReason(String withdrawalReason) { this.withdrawalReason = withdrawalReason; }

    public Instant getRequestedAt() { return requestedAt; }

    public Employee getRequestedByEmployee() { return requestedByEmployee; }
    public void setRequestedByEmployee(Employee requestedByEmployee) {
        this.requestedByEmployee = requestedByEmployee;
    }

    public String getRequestedByEmployeeCode() { return requestedByEmployeeCode; }
    public void setRequestedByEmployeeCode(String requestedByEmployeeCode) {
        this.requestedByEmployeeCode = requestedByEmployeeCode;
    }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public Employee getReviewedByEmployee() { return reviewedByEmployee; }
    public void setReviewedByEmployee(Employee reviewedByEmployee) {
        this.reviewedByEmployee = reviewedByEmployee;
    }

    public String getReviewedByEmployeeCode() { return reviewedByEmployeeCode; }
    public void setReviewedByEmployeeCode(String reviewedByEmployeeCode) {
        this.reviewedByEmployeeCode = reviewedByEmployeeCode;
    }

    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }

    public boolean isEntitlementRestored() { return entitlementRestored; }
    public void setEntitlementRestored(boolean entitlementRestored) {
        this.entitlementRestored = entitlementRestored;
    }

    public String getDownstreamBlockReason() { return downstreamBlockReason; }
    public void setDownstreamBlockReason(String downstreamBlockReason) {
        this.downstreamBlockReason = downstreamBlockReason;
    }

    public Long getVersion() { return version; }
}
