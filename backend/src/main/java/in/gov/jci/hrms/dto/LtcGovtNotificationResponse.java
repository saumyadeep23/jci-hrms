package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcGovtNotification;

import java.time.Instant;
import java.time.LocalDate;

public class LtcGovtNotificationResponse {

    private Long id;
    private String notificationRef;
    private String notificationNo;
    private LocalDate notificationDate;
    private String title;
    private String issuingAuthority;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private String applicability;
    private Integer affectedBlockStartYear;
    private Integer affectedBlockEndYear;
    private LocalDate originalBlockEndDate;
    private LocalDate extendedUntilDate;
    private String natureOfRelaxation;
    private String documentRef;
    private String remarks;
    private String status;
    private Long submittedBy;
    private Instant submittedAt;
    private Long reviewedBy;
    private Instant reviewedAt;
    private String reviewRemarks;
    private Long revokedBy;
    private Instant revokedAt;
    private String revocationRemarks;
    private Long version;
    private Instant createdAt;
    private Instant updatedAt;

    public LtcGovtNotificationResponse() {}

    public static LtcGovtNotificationResponse from(LtcGovtNotification n) {
        LtcGovtNotificationResponse r = new LtcGovtNotificationResponse();
        r.id = n.getId();
        r.notificationRef = n.getNotificationRef();
        r.notificationNo = n.getNotificationNo();
        r.notificationDate = n.getNotificationDate();
        r.title = n.getTitle();
        r.issuingAuthority = n.getIssuingAuthority();
        r.effectiveFrom = n.getEffectiveFrom();
        r.effectiveTo = n.getEffectiveTo();
        r.applicability = n.getApplicability();
        r.affectedBlockStartYear = n.getAffectedBlockStartYear();
        r.affectedBlockEndYear = n.getAffectedBlockEndYear();
        r.originalBlockEndDate = n.getOriginalBlockEndDate();
        r.extendedUntilDate = n.getExtendedUntilDate();
        r.natureOfRelaxation = n.getNatureOfRelaxation();
        r.documentRef = n.getDocumentRef();
        r.remarks = n.getRemarks();
        r.status = n.getStatus().name();
        r.submittedBy = n.getSubmittedBy();
        r.submittedAt = n.getSubmittedAt();
        r.reviewedBy = n.getReviewedBy();
        r.reviewedAt = n.getReviewedAt();
        r.reviewRemarks = n.getReviewRemarks();
        r.revokedBy = n.getRevokedBy();
        r.revokedAt = n.getRevokedAt();
        r.revocationRemarks = n.getRevocationRemarks();
        r.version = n.getVersion();
        r.createdAt = n.getCreatedAt();
        r.updatedAt = n.getUpdatedAt();
        return r;
    }

    public Long getId() { return id; }
    public String getNotificationRef() { return notificationRef; }
    public String getNotificationNo() { return notificationNo; }
    public LocalDate getNotificationDate() { return notificationDate; }
    public String getTitle() { return title; }
    public String getIssuingAuthority() { return issuingAuthority; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public String getApplicability() { return applicability; }
    public Integer getAffectedBlockStartYear() { return affectedBlockStartYear; }
    public Integer getAffectedBlockEndYear() { return affectedBlockEndYear; }
    public LocalDate getOriginalBlockEndDate() { return originalBlockEndDate; }
    public LocalDate getExtendedUntilDate() { return extendedUntilDate; }
    public String getNatureOfRelaxation() { return natureOfRelaxation; }
    public String getDocumentRef() { return documentRef; }
    public String getRemarks() { return remarks; }
    public String getStatus() { return status; }
    public Long getSubmittedBy() { return submittedBy; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Long getReviewedBy() { return reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewRemarks() { return reviewRemarks; }
    public Long getRevokedBy() { return revokedBy; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getRevocationRemarks() { return revocationRemarks; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
