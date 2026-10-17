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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/** Maker-checker governance record for LTC policy additions and amendments. */
@Entity
@Table(name = "ltc_policy_change_requests")
public class LtcPolicyChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_number", nullable = false, unique = true, length = 30)
    private String requestNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 30)
    private LtcChangeRequestType requestType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private LtcChangeRequestStatus status = LtcChangeRequestStatus.SUBMITTED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_authority_id")
    private LtcPolicyAuthority targetAuthority;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_rule_id")
    private LtcPolicyRule targetRule;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_dispensation_id")
    private LtcSpecialDispensation targetDispensation;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposed_payload", nullable = false)
    private String proposedPayload;

    @Column(name = "justification", nullable = false, columnDefinition = "TEXT")
    private String justification;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @CreationTimestamp
    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", columnDefinition = "TEXT")
    private String reviewRemarks;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version = 0;

    public Long getId() { return id; }
    public String getRequestNumber() { return requestNumber; }
    public void setRequestNumber(String requestNumber) { this.requestNumber = requestNumber; }
    public LtcChangeRequestType getRequestType() { return requestType; }
    public void setRequestType(LtcChangeRequestType requestType) { this.requestType = requestType; }
    public LtcChangeRequestStatus getStatus() { return status; }
    public void setStatus(LtcChangeRequestStatus status) { this.status = status; }
    public LtcPolicyAuthority getTargetAuthority() { return targetAuthority; }
    public void setTargetAuthority(LtcPolicyAuthority targetAuthority) { this.targetAuthority = targetAuthority; }
    public LtcPolicyRule getTargetRule() { return targetRule; }
    public void setTargetRule(LtcPolicyRule targetRule) { this.targetRule = targetRule; }
    public LtcSpecialDispensation getTargetDispensation() { return targetDispensation; }
    public void setTargetDispensation(LtcSpecialDispensation targetDispensation) { this.targetDispensation = targetDispensation; }
    public String getProposedPayload() { return proposedPayload; }
    public void setProposedPayload(String proposedPayload) { this.proposedPayload = proposedPayload; }
    public String getJustification() { return justification; }
    public void setJustification(String justification) { this.justification = justification; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }
    public Integer getVersion() { return version; }
}
