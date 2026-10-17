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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * LTC application lifecycle entity (LTC-3 + LTC-5).
 *
 * <p>State machine:
 * DRAFT → SUBMITTED → UNDER_SCRUTINY → RETURNED → (back to SUBMITTED on resubmit)
 * UNDER_SCRUTINY → RECOMMENDED → SANCTIONED (terminal)
 * UNDER_SCRUTINY → RETURNED  (→ SUBMITTED on resubmit → ...)
 * RECOMMENDED    → REJECTED  (terminal)
 *
 * <p>Entitlement lifecycle: AVAILABLE → RESERVED at SUBMIT; RESERVED → CONSUMED at SANCTION
 * via LTC-6 sanctionAndConsume(). Released to AVAILABLE on RETURN or REJECT.
 */
@Entity
@Table(name = "ltc_applications")
public class LtcApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_ref", length = 60)
    private String applicationRef;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "employee_code", nullable = false, length = 20)
    private String employeeCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "entitlement_id", nullable = false)
    private LtcEntitlementLedger entitlement;

    @Column(name = "ltc_type", nullable = false, length = 30)
    private String ltcType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LtcApplicationStatus status = LtcApplicationStatus.DRAFT;

    @Column(name = "scrutiny_route", nullable = false, length = 30)
    private String scrutinyRoute = "NORMAL";

    @Column(name = "journey_from", length = 300)
    private String journeyFrom;

    @Column(name = "journey_to", length = 300)
    private String journeyTo;

    @Column(name = "journey_start_date")
    private LocalDate journeyStartDate;

    @Column(name = "journey_end_date")
    private LocalDate journeyEndDate;

    @Column(name = "journey_mode", length = 20)
    private String journeyMode;

    @Column(name = "travel_category", length = 30)
    private String travelCategory;

    @Column(name = "journey_business_date")
    private LocalDate journeyBusinessDate;

    @Column(name = "alms_leave_application_id")
    private Long almsLeaveApplicationId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "travellers_snapshot", columnDefinition = "JSONB")
    private String travellersSnapshot;

    @Column(name = "application_remarks")
    private String applicationRemarks;

    @Column(name = "is_advance", nullable = false)
    private boolean advance = false;

    /** Employee declaration on the proforma: "Whether advance for availing LTC is required?" */
    @Column(name = "advance_requested")
    private Boolean advanceRequested;

    /** Free-text destination when ltcType is Anywhere-in-India; null for Home Town LTC. */
    @Column(name = "place_to_be_visited", length = 300)
    private String placeToBeVisited;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "scrutiny_officer_employee_id")
    private Employee scrutinyOfficer;

    @Column(name = "sanction_id")
    private Long sanctionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sanction_integration_snapshot", columnDefinition = "JSONB")
    private String sanctionIntegrationSnapshot;

    @Column(name = "submit_idempotency_key")
    private String submitIdempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    public LtcApplication() {}

    // ---- Getters / setters ----

    public Long getId() { return id; }

    public String getApplicationRef() { return applicationRef; }
    public void setApplicationRef(String applicationRef) { this.applicationRef = applicationRef; }

    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public LtcEntitlementLedger getEntitlement() { return entitlement; }
    public void setEntitlement(LtcEntitlementLedger entitlement) { this.entitlement = entitlement; }

    public String getLtcType() { return ltcType; }
    public void setLtcType(String ltcType) { this.ltcType = ltcType; }

    public LtcApplicationStatus getStatus() { return status; }
    public void setStatus(LtcApplicationStatus status) { this.status = status; }

    public String getScrutinyRoute() { return scrutinyRoute; }
    public void setScrutinyRoute(String scrutinyRoute) { this.scrutinyRoute = scrutinyRoute; }

    public String getJourneyFrom() { return journeyFrom; }
    public void setJourneyFrom(String journeyFrom) { this.journeyFrom = journeyFrom; }

    public String getJourneyTo() { return journeyTo; }
    public void setJourneyTo(String journeyTo) { this.journeyTo = journeyTo; }

    public LocalDate getJourneyStartDate() { return journeyStartDate; }
    public void setJourneyStartDate(LocalDate journeyStartDate) { this.journeyStartDate = journeyStartDate; }

    public LocalDate getJourneyEndDate() { return journeyEndDate; }
    public void setJourneyEndDate(LocalDate journeyEndDate) { this.journeyEndDate = journeyEndDate; }

    public String getJourneyMode() { return journeyMode; }
    public void setJourneyMode(String journeyMode) { this.journeyMode = journeyMode; }

    public String getTravelCategory() { return travelCategory; }
    public void setTravelCategory(String travelCategory) { this.travelCategory = travelCategory; }

    public LocalDate getJourneyBusinessDate() { return journeyBusinessDate; }
    public void setJourneyBusinessDate(LocalDate journeyBusinessDate) { this.journeyBusinessDate = journeyBusinessDate; }

    public Long getAlmsLeaveApplicationId() { return almsLeaveApplicationId; }
    public void setAlmsLeaveApplicationId(Long almsLeaveApplicationId) {
        this.almsLeaveApplicationId = almsLeaveApplicationId;
    }

    public String getTravellersSnapshot() { return travellersSnapshot; }
    public void setTravellersSnapshot(String travellersSnapshot) { this.travellersSnapshot = travellersSnapshot; }

    public String getApplicationRemarks() { return applicationRemarks; }
    public void setApplicationRemarks(String applicationRemarks) { this.applicationRemarks = applicationRemarks; }

    public boolean isAdvance() { return advance; }
    public void setAdvance(boolean advance) { this.advance = advance; }

    public Boolean getAdvanceRequested() { return advanceRequested; }
    public void setAdvanceRequested(Boolean advanceRequested) { this.advanceRequested = advanceRequested; }

    public String getPlaceToBeVisited() { return placeToBeVisited; }
    public void setPlaceToBeVisited(String placeToBeVisited) { this.placeToBeVisited = placeToBeVisited; }

    public Employee getScrutinyOfficer() { return scrutinyOfficer; }
    public void setScrutinyOfficer(Employee scrutinyOfficer) { this.scrutinyOfficer = scrutinyOfficer; }

    public Long getSanctionId() { return sanctionId; }
    public void setSanctionId(Long sanctionId) { this.sanctionId = sanctionId; }

    public String getSanctionIntegrationSnapshot() { return sanctionIntegrationSnapshot; }
    public void setSanctionIntegrationSnapshot(String snap) { this.sanctionIntegrationSnapshot = snap; }

    public String getSubmitIdempotencyKey() { return submitIdempotencyKey; }
    public void setSubmitIdempotencyKey(String submitIdempotencyKey) {
        this.submitIdempotencyKey = submitIdempotencyKey;
    }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    public Long getVersion() { return version; }
}
