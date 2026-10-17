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

import java.time.Instant;
import java.time.LocalDate;

/**
 * LTC-9 Government notification/relaxation/extension record.
 *
 * <p>Captures special DoPT/Government circulars that relax or extend LTC rules
 * (e.g., COVID carry-forward extensions, block period modifications). Governed by
 * maker-checker workflow. NEVER overwrites original policy or block history;
 * superseded rows are preserved with SUPERSEDED status.
 *
 * <p>An APPROVED notification records a Government relaxation but does NOT create
 * additional entitlement — the entitlement engine (LTC-1/LTC-2) remains authoritative.
 */
@Entity
@Table(name = "ltc_govt_notifications")
public class LtcGovtNotification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notification_ref", length = 60, unique = true)
    private String notificationRef;

    @Column(name = "notification_no", nullable = false, length = 200)
    private String notificationNo;

    @Column(name = "notification_date", nullable = false)
    private LocalDate notificationDate;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "issuing_authority", nullable = false, length = 300)
    private String issuingAuthority;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "applicability", columnDefinition = "TEXT")
    private String applicability;

    @Column(name = "affected_block_start_year")
    private Integer affectedBlockStartYear;

    @Column(name = "affected_block_end_year")
    private Integer affectedBlockEndYear;

    @Column(name = "original_block_end_date")
    private LocalDate originalBlockEndDate;

    @Column(name = "extended_until_date")
    private LocalDate extendedUntilDate;

    @Column(name = "nature_of_relaxation", nullable = false, columnDefinition = "TEXT")
    private String natureOfRelaxation;

    @Column(name = "document_ref", length = 500)
    private String documentRef;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LtcGovtNotificationStatus status = LtcGovtNotificationStatus.DRAFT;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "superseded_by_id")
    private LtcGovtNotification supersededBy;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_remarks", columnDefinition = "TEXT")
    private String reviewRemarks;

    @Column(name = "revoked_by")
    private Long revokedBy;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_remarks", columnDefinition = "TEXT")
    private String revocationRemarks;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public LtcGovtNotification() {}

    public Long getId() { return id; }

    public String getNotificationRef() { return notificationRef; }
    public void setNotificationRef(String notificationRef) { this.notificationRef = notificationRef; }

    public String getNotificationNo() { return notificationNo; }
    public void setNotificationNo(String notificationNo) { this.notificationNo = notificationNo; }

    public LocalDate getNotificationDate() { return notificationDate; }
    public void setNotificationDate(LocalDate notificationDate) { this.notificationDate = notificationDate; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getIssuingAuthority() { return issuingAuthority; }
    public void setIssuingAuthority(String issuingAuthority) { this.issuingAuthority = issuingAuthority; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }

    public String getApplicability() { return applicability; }
    public void setApplicability(String applicability) { this.applicability = applicability; }

    public Integer getAffectedBlockStartYear() { return affectedBlockStartYear; }
    public void setAffectedBlockStartYear(Integer affectedBlockStartYear) { this.affectedBlockStartYear = affectedBlockStartYear; }

    public Integer getAffectedBlockEndYear() { return affectedBlockEndYear; }
    public void setAffectedBlockEndYear(Integer affectedBlockEndYear) { this.affectedBlockEndYear = affectedBlockEndYear; }

    public LocalDate getOriginalBlockEndDate() { return originalBlockEndDate; }
    public void setOriginalBlockEndDate(LocalDate originalBlockEndDate) { this.originalBlockEndDate = originalBlockEndDate; }

    public LocalDate getExtendedUntilDate() { return extendedUntilDate; }
    public void setExtendedUntilDate(LocalDate extendedUntilDate) { this.extendedUntilDate = extendedUntilDate; }

    public String getNatureOfRelaxation() { return natureOfRelaxation; }
    public void setNatureOfRelaxation(String natureOfRelaxation) { this.natureOfRelaxation = natureOfRelaxation; }

    public String getDocumentRef() { return documentRef; }
    public void setDocumentRef(String documentRef) { this.documentRef = documentRef; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public LtcGovtNotificationStatus getStatus() { return status; }
    public void setStatus(LtcGovtNotificationStatus status) { this.status = status; }

    public LtcGovtNotification getSupersededBy() { return supersededBy; }
    public void setSupersededBy(LtcGovtNotification supersededBy) { this.supersededBy = supersededBy; }

    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewRemarks() { return reviewRemarks; }
    public void setReviewRemarks(String reviewRemarks) { this.reviewRemarks = reviewRemarks; }

    public Long getRevokedBy() { return revokedBy; }
    public void setRevokedBy(Long revokedBy) { this.revokedBy = revokedBy; }

    public Instant getRevokedAt() { return revokedAt; }
    public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }

    public String getRevocationRemarks() { return revocationRemarks; }
    public void setRevocationRemarks(String revocationRemarks) { this.revocationRemarks = revocationRemarks; }

    public Long getVersion() { return version; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
