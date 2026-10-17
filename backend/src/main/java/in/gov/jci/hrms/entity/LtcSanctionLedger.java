package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Immutable LTC sanction record created atomically via sanctionAndConsume.
 * No updates after INSERT.
 */
@Entity
@Table(name = "ltc_sanction_ledger")
public class LtcSanctionLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sanction_reference", nullable = false, length = 60, updatable = false)
    private String sanctionReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "entitlement_id", nullable = false, updatable = false)
    private LtcEntitlementLedger entitlement;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false, updatable = false)
    private Employee employee;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "employee_snapshot", nullable = false, columnDefinition = "jsonb", updatable = false)
    private String employeeSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "entitlement_snapshot", nullable = false, columnDefinition = "jsonb", updatable = false)
    private String entitlementSnapshot;

    @Column(name = "regime", nullable = false, length = 20, updatable = false)
    private String regime;

    @Column(name = "entitlement_type", nullable = false, length = 30, updatable = false)
    private String entitlementType;

    @Column(name = "block_start_year", updatable = false)
    private Integer blockStartYear;

    @Column(name = "block_end_year", updatable = false)
    private Integer blockEndYear;

    @Column(name = "sub_block_start_year", updatable = false)
    private Integer subBlockStartYear;

    @Column(name = "sub_block_end_year", updatable = false)
    private Integer subBlockEndYear;

    @Column(name = "fresh_recruit_service_year", updatable = false)
    private Integer freshRecruitServiceYear;

    @Column(name = "is_carry_forward", nullable = false, updatable = false)
    private boolean carryForward = false;

    @Column(name = "ltc1_rule_code", length = 60, updatable = false)
    private String ltc1RuleCode;

    @Column(name = "ltc1_rule_version", updatable = false)
    private Integer ltc1RuleVersion;

    @Column(name = "ltc1_source_classification", length = 30, updatable = false)
    private String ltc1SourceClassification;

    @Column(name = "home_town", length = 500, updatable = false)
    private String homeTown;

    @Column(name = "home_town_source", length = 40, updatable = false)
    private String homeTownSource;

    @Column(name = "journey_from", length = 300, updatable = false)
    private String journeyFrom;

    @Column(name = "journey_to", length = 300, updatable = false)
    private String journeyTo;

    @Column(name = "journey_start_date", updatable = false)
    private LocalDate journeyStartDate;

    @Column(name = "journey_end_date", updatable = false)
    private LocalDate journeyEndDate;

    @Column(name = "traveller_count", updatable = false)
    private Integer travellerCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "travellers_snapshot", columnDefinition = "jsonb", updatable = false)
    private String travellersSnapshot;

    @Column(name = "alms_leave_type", length = 60, updatable = false)
    private String almsLeaveType;

    @Column(name = "alms_leave_days", updatable = false)
    private Integer almsLeaveDays;

    @Column(name = "ta_entitlement_class", length = 20, updatable = false)
    private String taEntitlementClass;

    @Column(name = "da_entitlement_days", updatable = false)
    private Integer daEntitlementDays;

    @Column(name = "recommending_authority_id", updatable = false)
    private Long recommendingAuthorityId;

    @Column(name = "recommending_authority_name", length = 300, updatable = false)
    private String recommendingAuthorityName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "recommending_authority_snapshot", columnDefinition = "jsonb", updatable = false)
    private String recommendingAuthoritySnapshot;

    @Column(name = "sanctioning_authority_id", updatable = false)
    private Long sanctioningAuthorityId;

    @Column(name = "sanctioning_authority_name", length = 300, updatable = false)
    private String sanctioningAuthorityName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sanctioning_authority_snapshot", columnDefinition = "jsonb", updatable = false)
    private String sanctioningAuthoritySnapshot;

    @Column(name = "sanctioned_at", nullable = false, updatable = false)
    private Instant sanctionedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "entitlement_version_at_sanction", nullable = false, updatable = false)
    private Long entitlementVersionAtSanction;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tada_journey_snapshot", columnDefinition = "jsonb")
    private String tadaJourneySnapshot;

    public LtcSanctionLedger() {}

    // ---- Getters (no setters for immutable fields; constructor-set via builder) ----

    public Long getId() { return id; }

    public String getSanctionReference() { return sanctionReference; }
    public void setSanctionReference(String sanctionReference) { this.sanctionReference = sanctionReference; }

    public LtcEntitlementLedger getEntitlement() { return entitlement; }
    public void setEntitlement(LtcEntitlementLedger entitlement) { this.entitlement = entitlement; }

    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }

    public String getEmployeeSnapshot() { return employeeSnapshot; }
    public void setEmployeeSnapshot(String employeeSnapshot) { this.employeeSnapshot = employeeSnapshot; }

    public String getEntitlementSnapshot() { return entitlementSnapshot; }
    public void setEntitlementSnapshot(String entitlementSnapshot) { this.entitlementSnapshot = entitlementSnapshot; }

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
    public void setFreshRecruitServiceYear(Integer y) { this.freshRecruitServiceYear = y; }

    public boolean isCarryForward() { return carryForward; }
    public void setCarryForward(boolean carryForward) { this.carryForward = carryForward; }

    public String getLtc1RuleCode() { return ltc1RuleCode; }
    public void setLtc1RuleCode(String ltc1RuleCode) { this.ltc1RuleCode = ltc1RuleCode; }

    public Integer getLtc1RuleVersion() { return ltc1RuleVersion; }
    public void setLtc1RuleVersion(Integer ltc1RuleVersion) { this.ltc1RuleVersion = ltc1RuleVersion; }

    public String getLtc1SourceClassification() { return ltc1SourceClassification; }
    public void setLtc1SourceClassification(String c) { this.ltc1SourceClassification = c; }

    public String getHomeTown() { return homeTown; }
    public void setHomeTown(String homeTown) { this.homeTown = homeTown; }

    public String getHomeTownSource() { return homeTownSource; }
    public void setHomeTownSource(String homeTownSource) { this.homeTownSource = homeTownSource; }

    public String getJourneyFrom() { return journeyFrom; }
    public void setJourneyFrom(String journeyFrom) { this.journeyFrom = journeyFrom; }

    public String getJourneyTo() { return journeyTo; }
    public void setJourneyTo(String journeyTo) { this.journeyTo = journeyTo; }

    public LocalDate getJourneyStartDate() { return journeyStartDate; }
    public void setJourneyStartDate(LocalDate journeyStartDate) { this.journeyStartDate = journeyStartDate; }

    public LocalDate getJourneyEndDate() { return journeyEndDate; }
    public void setJourneyEndDate(LocalDate journeyEndDate) { this.journeyEndDate = journeyEndDate; }

    public Integer getTravellerCount() { return travellerCount; }
    public void setTravellerCount(Integer travellerCount) { this.travellerCount = travellerCount; }

    public String getTravellersSnapshot() { return travellersSnapshot; }
    public void setTravellersSnapshot(String travellersSnapshot) { this.travellersSnapshot = travellersSnapshot; }

    public String getAlmsLeaveType() { return almsLeaveType; }
    public void setAlmsLeaveType(String almsLeaveType) { this.almsLeaveType = almsLeaveType; }

    public Integer getAlmsLeaveDays() { return almsLeaveDays; }
    public void setAlmsLeaveDays(Integer almsLeaveDays) { this.almsLeaveDays = almsLeaveDays; }

    public String getTaEntitlementClass() { return taEntitlementClass; }
    public void setTaEntitlementClass(String taEntitlementClass) { this.taEntitlementClass = taEntitlementClass; }

    public Integer getDaEntitlementDays() { return daEntitlementDays; }
    public void setDaEntitlementDays(Integer daEntitlementDays) { this.daEntitlementDays = daEntitlementDays; }

    public Long getRecommendingAuthorityId() { return recommendingAuthorityId; }
    public void setRecommendingAuthorityId(Long recommendingAuthorityId) { this.recommendingAuthorityId = recommendingAuthorityId; }

    public String getRecommendingAuthorityName() { return recommendingAuthorityName; }
    public void setRecommendingAuthorityName(String recommendingAuthorityName) { this.recommendingAuthorityName = recommendingAuthorityName; }

    public String getRecommendingAuthoritySnapshot() { return recommendingAuthoritySnapshot; }
    public void setRecommendingAuthoritySnapshot(String s) { this.recommendingAuthoritySnapshot = s; }

    public Long getSanctioningAuthorityId() { return sanctioningAuthorityId; }
    public void setSanctioningAuthorityId(Long sanctioningAuthorityId) { this.sanctioningAuthorityId = sanctioningAuthorityId; }

    public String getSanctioningAuthorityName() { return sanctioningAuthorityName; }
    public void setSanctioningAuthorityName(String sanctioningAuthorityName) { this.sanctioningAuthorityName = sanctioningAuthorityName; }

    public String getSanctioningAuthoritySnapshot() { return sanctioningAuthoritySnapshot; }
    public void setSanctioningAuthoritySnapshot(String s) { this.sanctioningAuthoritySnapshot = s; }

    public Instant getSanctionedAt() { return sanctionedAt; }
    public void setSanctionedAt(Instant sanctionedAt) { this.sanctionedAt = sanctionedAt; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }

    public Long getEntitlementVersionAtSanction() { return entitlementVersionAtSanction; }
    public void setEntitlementVersionAtSanction(Long entitlementVersionAtSanction) {
        this.entitlementVersionAtSanction = entitlementVersionAtSanction;
    }

    public String getTadaJourneySnapshot() { return tadaJourneySnapshot; }
    public void setTadaJourneySnapshot(String tadaJourneySnapshot) { this.tadaJourneySnapshot = tadaJourneySnapshot; }
}
