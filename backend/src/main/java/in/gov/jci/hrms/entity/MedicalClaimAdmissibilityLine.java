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
 * MED-4: claimed/ceiling/allowed/disallowed for one frozen {@link MedicalClaimSubmissionLine},
 * computed once at submission time against MED-1's {@link MedicalRateMaster} and never
 * recomputed later against a newer rate - {@code matchedRateMasterVersion} pins exactly which
 * version was used. The {@code hr*} columns are MED-5's reasoned override on this same row so
 * claimed/system-reference/HR-allowed amounts stay aligned per line, per
 * MEDICAL_WORKFLOW_REQUIREMENTS.md point 5 ("side-by-side ... Preserve both system reference and
 * reviewer decision").
 */
@Entity
@Table(name = "medical_claim_admissibility_lines")
public class MedicalClaimAdmissibilityLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_line_id", nullable = false, unique = true)
    private MedicalClaimSubmissionLine submissionLine;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "matched_rate_master_id")
    private MedicalRateMaster matchedRateMaster;

    @Column(name = "matched_rate_master_version")
    private Integer matchedRateMasterVersion;

    @Column(name = "claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "ceiling_amount", precision = 12, scale = 2)
    private BigDecimal ceilingAmount;

    @Column(name = "allowed_amount", precision = 12, scale = 2)
    private BigDecimal allowedAmount;

    @Column(name = "disallowed_amount", precision = 12, scale = 2)
    private BigDecimal disallowedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private MedicalAdmissibilityStatus status;

    @Column(name = "reason_code", nullable = false, length = 60)
    private String reasonCode;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    // ---- MED-5: HR Bill Section override ----

    @Column(name = "hr_allowed_amount", precision = 12, scale = 2)
    private BigDecimal hrAllowedAmount;

    @Column(name = "hr_decision_reason", length = 1000)
    private String hrDecisionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hr_decided_by_employee_id")
    private Employee hrDecidedBy;

    @Column(name = "hr_decided_at")
    private Instant hrDecidedAt;

    protected MedicalClaimAdmissibilityLine() {
    }

    public MedicalClaimAdmissibilityLine(MedicalClaimSubmissionLine submissionLine, MedicalRateMaster matchedRateMaster,
                                          BigDecimal claimedAmount, BigDecimal ceilingAmount, BigDecimal allowedAmount,
                                          BigDecimal disallowedAmount, MedicalAdmissibilityStatus status, String reasonCode,
                                          Instant computedAt) {
        this.submissionLine = submissionLine;
        this.matchedRateMaster = matchedRateMaster;
        this.matchedRateMasterVersion = matchedRateMaster != null ? matchedRateMaster.getVersion() : null;
        this.claimedAmount = claimedAmount;
        this.ceilingAmount = ceilingAmount;
        this.allowedAmount = allowedAmount;
        this.disallowedAmount = disallowedAmount;
        this.status = status;
        this.reasonCode = reasonCode;
        this.computedAt = computedAt;
    }

    public Long getId() { return id; }
    public MedicalClaimSubmissionLine getSubmissionLine() { return submissionLine; }
    public MedicalRateMaster getMatchedRateMaster() { return matchedRateMaster; }
    public Integer getMatchedRateMasterVersion() { return matchedRateMasterVersion; }
    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public BigDecimal getCeilingAmount() { return ceilingAmount; }
    public BigDecimal getAllowedAmount() { return allowedAmount; }
    public BigDecimal getDisallowedAmount() { return disallowedAmount; }
    public MedicalAdmissibilityStatus getStatus() { return status; }
    public String getReasonCode() { return reasonCode; }
    public Instant getComputedAt() { return computedAt; }
    public BigDecimal getHrAllowedAmount() { return hrAllowedAmount; }
    public String getHrDecisionReason() { return hrDecisionReason; }
    public Employee getHrDecidedBy() { return hrDecidedBy; }
    public Instant getHrDecidedAt() { return hrDecidedAt; }

    /** MED-5: HR Bill Section's reasoned override - never silently replaces the system reference above, both stay visible. */
    public void recordHrDecision(BigDecimal hrAllowedAmount, String reason, Employee by, Instant at) {
        this.hrAllowedAmount = hrAllowedAmount;
        this.hrDecisionReason = reason;
        this.hrDecidedBy = by;
        this.hrDecidedAt = at;
    }
}
