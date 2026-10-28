package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * STABLE - one row per liability for its entire remittance life, never replaced on retry or on a
 * material-instruction change (those create a new {@link RemittanceItemInstructionRevision} instead,
 * referenced by {@link #currentRevisionId}). {@code status}, {@code postingStatus}, and {@code
 * underInvestigation} are three INDEPENDENT axes - a posting failure never rolls {@code status} back
 * off {@code PAID}, and opening a duplicate-payment investigation never overwrites a confirmed
 * {@code PAID}/{@code FAILED} status either (V275 - a prior revision of this class wrongly set
 * {@code status} itself to a since-removed {@code UNDER_INVESTIGATION} value, clobbering the settled
 * fact). {@code underInvestigation} independently freezes resubmit/release/posting-retry/new-allocation
 * for this liability until a human resolves the exception with evidence - see {@code
 * RemittanceService}'s handling of it.
 */
@Entity
@Table(name = "remittance_items")
public class RemittanceItem {

    public static final String PAYROLL_NET = "PAYROLL_NET";
    public static final String CLAIM_SUPPLEMENTARY_BILL = "CLAIM_SUPPLEMENTARY_BILL";
    public static final String LEAVE_SUPPLEMENTARY_DISBURSEMENT = "LEAVE_SUPPLEMENTARY_DISBURSEMENT";
    public static final String TERMINAL_SETTLEMENT_BENEFICIARY = "TERMINAL_SETTLEMENT_BENEFICIARY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "allocation_id", nullable = false, updatable = false, unique = true)
    private Long allocationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id")
    private RemittanceBatch batch;

    @Column(name = "source_type", nullable = false, updatable = false, length = 40)
    private String sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RemittanceItemStatus status = RemittanceItemStatus.ALLOCATED;

    @Enumerated(EnumType.STRING)
    @Column(name = "posting_status", nullable = false, length = 20)
    private RemittancePostingStatus postingStatus = RemittancePostingStatus.NOT_REQUIRED_YET;

    @Column(name = "posting_error", columnDefinition = "TEXT")
    private String postingError;

    @Column(name = "posting_attempts", nullable = false)
    private int postingAttempts;

    @Column(name = "current_revision_id")
    private Long currentRevisionId;

    @Column(name = "under_investigation", nullable = false)
    private boolean underInvestigation;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected RemittanceItem() {
    }

    public RemittanceItem(Long allocationId, RemittanceBatch batch, String sourceType, Long sourceId, Employee employee) {
        this.allocationId = allocationId;
        this.batch = batch;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.employee = employee;
    }

    public Long getId() { return id; }
    public Long getAllocationId() { return allocationId; }
    public RemittanceBatch getBatch() { return batch; }
    public String getSourceType() { return sourceType; }
    public Long getSourceId() { return sourceId; }
    public Employee getEmployee() { return employee; }
    public RemittanceItemStatus getStatus() { return status; }
    public void setStatus(RemittanceItemStatus status) { this.status = status; }
    public RemittancePostingStatus getPostingStatus() { return postingStatus; }
    public void setPostingStatus(RemittancePostingStatus postingStatus) { this.postingStatus = postingStatus; }
    public String getPostingError() { return postingError; }
    public void setPostingError(String postingError) { this.postingError = postingError; }
    public int getPostingAttempts() { return postingAttempts; }
    public void incrementPostingAttempts() { this.postingAttempts++; }
    public Long getCurrentRevisionId() { return currentRevisionId; }
    public void setCurrentRevisionId(Long currentRevisionId) { this.currentRevisionId = currentRevisionId; }
    public boolean isUnderInvestigation() { return underInvestigation; }
    public void setUnderInvestigation(boolean underInvestigation) { this.underInvestigation = underInvestigation; }
}
