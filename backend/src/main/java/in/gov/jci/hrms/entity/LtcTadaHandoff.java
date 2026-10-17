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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * LTC-8 TA/DA handoff record.
 *
 * <p>One row per sanctioned LTC application. Provides the TA/DA claims module with the
 * sanctioned LTC reference so the employee can raise a reimbursement claim.
 *
 * <p>LTC is responsible for creating and maintaining this record. TA/DA module owns claim
 * creation, fare eligibility, bills, and settlement. TA/DA acknowledges by setting
 * handoff_status = ACKNOWLEDGED.
 */
@Entity
@Table(name = "ltc_tada_handoff")
public class LtcTadaHandoff {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sanction_id", nullable = false, unique = true)
    private LtcSanctionLedger sanction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private LtcApplication application;

    @Column(name = "employee_code", nullable = false, length = 20)
    private String employeeCode;

    @Column(name = "sanction_reference", nullable = false, length = 60)
    private String sanctionReference;

    @Column(name = "ta_entitlement_class", length = 20)
    private String taEntitlementClass;

    @Column(name = "da_entitlement_days")
    private Integer daEntitlementDays;

    @Column(name = "journey_start_date")
    private LocalDate journeyStartDate;

    @Column(name = "journey_end_date")
    private LocalDate journeyEndDate;

    @Column(name = "journey_from", length = 300)
    private String journeyFrom;

    @Column(name = "journey_to", length = 300)
    private String journeyTo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "travellers_snapshot", columnDefinition = "jsonb")
    private String travellersSnapshot;

    @Column(name = "alms_leave_type", length = 60)
    private String almsLeaveType;

    @Column(name = "alms_leave_days")
    private Integer almsLeaveDays;

    @Column(name = "entitlement_type", nullable = false, length = 30)
    private String entitlementType;

    @Column(name = "block_start_year")
    private Integer blockStartYear;

    @Column(name = "block_end_year")
    private Integer blockEndYear;

    @Column(name = "is_fresh_recruit", nullable = false)
    private boolean freshRecruit = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "handoff_status", nullable = false, length = 20)
    private LtcHandoffStatus handoffStatus = LtcHandoffStatus.PENDING;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "cancellation_status", length = 30)
    private String cancellationStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 120)
    private String idempotencyKey;

    public LtcTadaHandoff() {}

    public Long getId() { return id; }

    public LtcSanctionLedger getSanction() { return sanction; }
    public void setSanction(LtcSanctionLedger sanction) { this.sanction = sanction; }

    public LtcApplication getApplication() { return application; }
    public void setApplication(LtcApplication application) { this.application = application; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public String getSanctionReference() { return sanctionReference; }
    public void setSanctionReference(String sanctionReference) { this.sanctionReference = sanctionReference; }

    public String getTaEntitlementClass() { return taEntitlementClass; }
    public void setTaEntitlementClass(String taEntitlementClass) {
        this.taEntitlementClass = taEntitlementClass;
    }

    public Integer getDaEntitlementDays() { return daEntitlementDays; }
    public void setDaEntitlementDays(Integer daEntitlementDays) { this.daEntitlementDays = daEntitlementDays; }

    public LocalDate getJourneyStartDate() { return journeyStartDate; }
    public void setJourneyStartDate(LocalDate journeyStartDate) { this.journeyStartDate = journeyStartDate; }

    public LocalDate getJourneyEndDate() { return journeyEndDate; }
    public void setJourneyEndDate(LocalDate journeyEndDate) { this.journeyEndDate = journeyEndDate; }

    public String getJourneyFrom() { return journeyFrom; }
    public void setJourneyFrom(String journeyFrom) { this.journeyFrom = journeyFrom; }

    public String getJourneyTo() { return journeyTo; }
    public void setJourneyTo(String journeyTo) { this.journeyTo = journeyTo; }

    public String getTravellersSnapshot() { return travellersSnapshot; }
    public void setTravellersSnapshot(String travellersSnapshot) {
        this.travellersSnapshot = travellersSnapshot;
    }

    public String getAlmsLeaveType() { return almsLeaveType; }
    public void setAlmsLeaveType(String almsLeaveType) { this.almsLeaveType = almsLeaveType; }

    public Integer getAlmsLeaveDays() { return almsLeaveDays; }
    public void setAlmsLeaveDays(Integer almsLeaveDays) { this.almsLeaveDays = almsLeaveDays; }

    public String getEntitlementType() { return entitlementType; }
    public void setEntitlementType(String entitlementType) { this.entitlementType = entitlementType; }

    public Integer getBlockStartYear() { return blockStartYear; }
    public void setBlockStartYear(Integer blockStartYear) { this.blockStartYear = blockStartYear; }

    public Integer getBlockEndYear() { return blockEndYear; }
    public void setBlockEndYear(Integer blockEndYear) { this.blockEndYear = blockEndYear; }

    public boolean isFreshRecruit() { return freshRecruit; }
    public void setFreshRecruit(boolean freshRecruit) { this.freshRecruit = freshRecruit; }

    public LtcHandoffStatus getHandoffStatus() { return handoffStatus; }
    public void setHandoffStatus(LtcHandoffStatus handoffStatus) { this.handoffStatus = handoffStatus; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(Instant acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }

    public String getCancellationStatus() { return cancellationStatus; }
    public void setCancellationStatus(String cancellationStatus) {
        this.cancellationStatus = cancellationStatus;
    }

    public Instant getCreatedAt() { return createdAt; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
}
