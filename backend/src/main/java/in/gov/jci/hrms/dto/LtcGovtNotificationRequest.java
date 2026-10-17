package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public class LtcGovtNotificationRequest {

    @NotBlank
    private String notificationNo;

    @NotNull
    private LocalDate notificationDate;

    @NotBlank
    private String title;

    @NotBlank
    private String issuingAuthority;

    @NotNull
    private LocalDate effectiveFrom;

    private LocalDate effectiveTo;

    private String applicability;

    private Integer affectedBlockStartYear;
    private Integer affectedBlockEndYear;

    private LocalDate originalBlockEndDate;
    private LocalDate extendedUntilDate;

    @NotBlank
    private String natureOfRelaxation;

    private String documentRef;
    private String remarks;

    private String justification;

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

    public String getJustification() { return justification; }
    public void setJustification(String justification) { this.justification = justification; }
}
