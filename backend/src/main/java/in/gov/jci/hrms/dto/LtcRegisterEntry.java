package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/** One row in the LTC application register. */
public class LtcRegisterEntry {

    private Long applicationId;
    private String applicationRef;
    private String employeeCode;
    private String employeeName;
    private String ltcType;
    private String regime;
    private String entitlementType;
    private Integer blockStartYear;
    private Integer blockEndYear;
    private Integer subBlockStartYear;
    private Integer subBlockEndYear;
    private Integer freshRecruitServiceYear;
    private boolean carryForward;
    private String applicationStatus;
    private String scrutinyRoute;
    private LocalDate journeyStartDate;
    private LocalDate journeyEndDate;
    private String journeyFrom;
    private String journeyTo;
    private Instant submittedAt;
    private Instant createdAt;

    // Sanction details (null if not yet sanctioned)
    private String sanctionRef;
    private Instant sanctionedAt;

    // Withdrawal details (null if no withdrawal)
    private String withdrawalRef;
    private String withdrawalStatus;

    // Handoff status
    private String serviceBookHandoffStatus;
    private String tadaHandoffStatus;

    public LtcRegisterEntry() {}

    public Long getApplicationId() { return applicationId; }
    public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }

    public String getApplicationRef() { return applicationRef; }
    public void setApplicationRef(String applicationRef) { this.applicationRef = applicationRef; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public String getEmployeeName() { return employeeName; }
    public void setEmployeeName(String employeeName) { this.employeeName = employeeName; }

    public String getLtcType() { return ltcType; }
    public void setLtcType(String ltcType) { this.ltcType = ltcType; }

    public String getRegime() { return regime; }
    public void setRegime(String regime) { this.regime = regime; }

    public String getEntitlementType() { return entitlementType; }
    public void setEntitlementType(String entitlementType) { this.entitlementType = entitlementType; }

    public Integer getBlockStartYear() { return blockStartYear; }
    public void setBlockStartYear(Integer blockStartYear) { this.blockStartYear = blockStartYear; }

    public Integer getBlockEndYear() { return blockEndYear; }
    public void setBlockEndYear(Integer blockEndYear) { this.blockEndYear = blockEndYear; }

    public Integer getSubBlockStartYear() { return subBlockStartYear; }
    public void setSubBlockStartYear(Integer subBlockStartYear) { this.subBlockStartYear = subBlockStartYear; }

    public Integer getSubBlockEndYear() { return subBlockEndYear; }
    public void setSubBlockEndYear(Integer subBlockEndYear) { this.subBlockEndYear = subBlockEndYear; }

    public Integer getFreshRecruitServiceYear() { return freshRecruitServiceYear; }
    public void setFreshRecruitServiceYear(Integer freshRecruitServiceYear) { this.freshRecruitServiceYear = freshRecruitServiceYear; }

    public boolean isCarryForward() { return carryForward; }
    public void setCarryForward(boolean carryForward) { this.carryForward = carryForward; }

    public String getApplicationStatus() { return applicationStatus; }
    public void setApplicationStatus(String applicationStatus) { this.applicationStatus = applicationStatus; }

    public String getScrutinyRoute() { return scrutinyRoute; }
    public void setScrutinyRoute(String scrutinyRoute) { this.scrutinyRoute = scrutinyRoute; }

    public LocalDate getJourneyStartDate() { return journeyStartDate; }
    public void setJourneyStartDate(LocalDate journeyStartDate) { this.journeyStartDate = journeyStartDate; }

    public LocalDate getJourneyEndDate() { return journeyEndDate; }
    public void setJourneyEndDate(LocalDate journeyEndDate) { this.journeyEndDate = journeyEndDate; }

    public String getJourneyFrom() { return journeyFrom; }
    public void setJourneyFrom(String journeyFrom) { this.journeyFrom = journeyFrom; }

    public String getJourneyTo() { return journeyTo; }
    public void setJourneyTo(String journeyTo) { this.journeyTo = journeyTo; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public String getSanctionRef() { return sanctionRef; }
    public void setSanctionRef(String sanctionRef) { this.sanctionRef = sanctionRef; }

    public Instant getSanctionedAt() { return sanctionedAt; }
    public void setSanctionedAt(Instant sanctionedAt) { this.sanctionedAt = sanctionedAt; }

    public String getWithdrawalRef() { return withdrawalRef; }
    public void setWithdrawalRef(String withdrawalRef) { this.withdrawalRef = withdrawalRef; }

    public String getWithdrawalStatus() { return withdrawalStatus; }
    public void setWithdrawalStatus(String withdrawalStatus) { this.withdrawalStatus = withdrawalStatus; }

    public String getServiceBookHandoffStatus() { return serviceBookHandoffStatus; }
    public void setServiceBookHandoffStatus(String serviceBookHandoffStatus) { this.serviceBookHandoffStatus = serviceBookHandoffStatus; }

    public String getTadaHandoffStatus() { return tadaHandoffStatus; }
    public void setTadaHandoffStatus(String tadaHandoffStatus) { this.tadaHandoffStatus = tadaHandoffStatus; }
}
