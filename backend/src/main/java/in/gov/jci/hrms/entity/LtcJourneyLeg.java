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

import java.time.Instant;
import java.time.LocalDate;

/**
 * One leg of a (possibly multi-modal) LTC journey itinerary.
 *
 * <p>One {@link LtcApplication} has 1:N legs, ordered by {@code sequenceNo}. Each leg carries
 * its own journey mode/category and is resolved independently against the authoritative TA/DA
 * module ({@code tada_journey_entitlement}, via {@code TadaJourneyEntitlementAdapter}) —
 * changing one leg never re-resolves another. The resolved snapshot on this row is re-resolved
 * live on every leg edit and re-resolved once more (and then frozen, since legs become immutable
 * once the parent application is SANCTIONED) immediately before sanction, so a later policy
 * change never rewrites a historical sanction's evidence.
 */
@Entity
@Table(name = "ltc_journey_legs")
public class LtcJourneyLeg {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private LtcApplication application;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(name = "from_place", nullable = false, length = 300)
    private String fromPlace;

    @Column(name = "to_place", nullable = false, length = 300)
    private String toPlace;

    @Column(name = "journey_date", nullable = false)
    private LocalDate journeyDate;

    @Column(name = "journey_mode", nullable = false, length = 20)
    private String journeyMode;

    @Column(name = "travel_category", nullable = false, length = 30)
    private String travelCategory;

    @Column(name = "resolution_state", length = 20)
    private String resolutionState;

    @Column(name = "resolved_class_code", length = 50)
    private String resolvedClassCode;

    @Column(name = "resolved_class_label", length = 100)
    private String resolvedClassLabel;

    @Column(name = "resolved_policy_code", length = 60)
    private String resolvedPolicyCode;

    @Column(name = "resolved_policy_version")
    private Integer resolvedPolicyVersion;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public LtcJourneyLeg() {}

    public Long getId() { return id; }

    public LtcApplication getApplication() { return application; }
    public void setApplication(LtcApplication application) { this.application = application; }

    public Integer getSequenceNo() { return sequenceNo; }
    public void setSequenceNo(Integer sequenceNo) { this.sequenceNo = sequenceNo; }

    public String getFromPlace() { return fromPlace; }
    public void setFromPlace(String fromPlace) { this.fromPlace = fromPlace; }

    public String getToPlace() { return toPlace; }
    public void setToPlace(String toPlace) { this.toPlace = toPlace; }

    public LocalDate getJourneyDate() { return journeyDate; }
    public void setJourneyDate(LocalDate journeyDate) { this.journeyDate = journeyDate; }

    public String getJourneyMode() { return journeyMode; }
    public void setJourneyMode(String journeyMode) { this.journeyMode = journeyMode; }

    public String getTravelCategory() { return travelCategory; }
    public void setTravelCategory(String travelCategory) { this.travelCategory = travelCategory; }

    public String getResolutionState() { return resolutionState; }
    public void setResolutionState(String resolutionState) { this.resolutionState = resolutionState; }

    public String getResolvedClassCode() { return resolvedClassCode; }
    public void setResolvedClassCode(String resolvedClassCode) { this.resolvedClassCode = resolvedClassCode; }

    public String getResolvedClassLabel() { return resolvedClassLabel; }
    public void setResolvedClassLabel(String resolvedClassLabel) { this.resolvedClassLabel = resolvedClassLabel; }

    public String getResolvedPolicyCode() { return resolvedPolicyCode; }
    public void setResolvedPolicyCode(String resolvedPolicyCode) { this.resolvedPolicyCode = resolvedPolicyCode; }

    public Integer getResolvedPolicyVersion() { return resolvedPolicyVersion; }
    public void setResolvedPolicyVersion(Integer resolvedPolicyVersion) { this.resolvedPolicyVersion = resolvedPolicyVersion; }

    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public boolean isResolved() { return "RESOLVED".equals(resolutionState); }
}
