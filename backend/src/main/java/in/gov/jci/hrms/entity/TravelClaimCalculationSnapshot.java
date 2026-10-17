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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * TA2's immutable, versioned calculation result for a {@link TravelClaim} - one row per
 * recalculation, never updated or overwritten (a new {@code calculateAndSnapshot} call always
 * inserts the next {@code snapshotVersion}). Read-only/preview in nature - no {@code isFinal} column,
 * since finalization belongs to a later claim/sanction stage.
 *
 * <p>Component totals are populated independently of one another: a component that is deferred
 * (accommodation {@code ACTUAL}, DA {@code ACTUAL_UP_TO_CEILING}), gapped, non-admissible, or
 * incomplete only leaves itself null - it never blanks a sibling component. The four boolean flags
 * distinguish *why* a component has no number, rather than one blanket "has gap" flag:
 * {@code hasIncompleteInput} (a fact was never captured), {@code hasPolicyConfigurationGap} (the
 * policy tables don't cover a fully-described case), {@code hasNonAdmissibleItem} (policy says "no"),
 * {@code hasAmountDeferredToTa3} (fully resolved and valid, amount pending TA3's actual-expense
 * capture).
 */
@Entity
@Table(name = "travel_claim_calculation_snapshots")
public class TravelClaimCalculationSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @Column(name = "snapshot_version", nullable = false)
    private Integer snapshotVersion;

    @Column(name = "policy_id")
    private Long policyId;

    @Column(name = "policy_code", length = 50)
    private String policyCode;

    @Column(name = "policy_version")
    private Integer policyVersion;

    @Column(name = "grade_scale_id")
    private Long gradeScaleId;

    @Column(name = "journey_component_total", precision = 12, scale = 2)
    private BigDecimal journeyComponentTotal;

    @Column(name = "road_component_total", precision = 12, scale = 2)
    private BigDecimal roadComponentTotal;

    @Column(name = "local_tour_component_total", precision = 12, scale = 2)
    private BigDecimal localTourComponentTotal;

    @Column(name = "accommodation_component_total", precision = 12, scale = 2)
    private BigDecimal accommodationComponentTotal;

    @Column(name = "da_component_total", precision = 12, scale = 2)
    private BigDecimal daComponentTotal;

    @Column(name = "grand_total", precision = 12, scale = 2)
    private BigDecimal grandTotal;

    @Column(name = "has_incomplete_input", nullable = false)
    private boolean hasIncompleteInput;

    @Column(name = "has_policy_configuration_gap", nullable = false)
    private boolean hasPolicyConfigurationGap;

    @Column(name = "has_non_admissible_item", nullable = false)
    private boolean hasNonAdmissibleItem;

    @Column(name = "has_amount_deferred_to_ta3", nullable = false)
    private boolean hasAmountDeferredToTa3;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "journey_eligibility_detail", columnDefinition = "jsonb")
    private String journeyEligibilityDetail;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "road_local_tour_detail", columnDefinition = "jsonb")
    private String roadLocalTourDetail;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "accommodation_detail", columnDefinition = "jsonb")
    private String accommodationDetail;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "day_wise_da_detail", columnDefinition = "jsonb")
    private String dayWiseDaDetail;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "employee_context_snapshot", columnDefinition = "jsonb")
    private String employeeContextSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_fact_snapshot", columnDefinition = "jsonb")
    private String sourceFactSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warnings_and_gaps", columnDefinition = "jsonb")
    private String warningsAndGaps;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "created_by", nullable = false, length = 100)
    private String createdBy;

    public TravelClaimCalculationSnapshot() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public Integer getSnapshotVersion() { return snapshotVersion; }
    public void setSnapshotVersion(Integer snapshotVersion) { this.snapshotVersion = snapshotVersion; }

    public Long getPolicyId() { return policyId; }
    public void setPolicyId(Long policyId) { this.policyId = policyId; }

    public String getPolicyCode() { return policyCode; }
    public void setPolicyCode(String policyCode) { this.policyCode = policyCode; }

    public Integer getPolicyVersion() { return policyVersion; }
    public void setPolicyVersion(Integer policyVersion) { this.policyVersion = policyVersion; }

    public Long getGradeScaleId() { return gradeScaleId; }
    public void setGradeScaleId(Long gradeScaleId) { this.gradeScaleId = gradeScaleId; }

    public BigDecimal getJourneyComponentTotal() { return journeyComponentTotal; }
    public void setJourneyComponentTotal(BigDecimal journeyComponentTotal) { this.journeyComponentTotal = journeyComponentTotal; }

    public BigDecimal getRoadComponentTotal() { return roadComponentTotal; }
    public void setRoadComponentTotal(BigDecimal roadComponentTotal) { this.roadComponentTotal = roadComponentTotal; }

    public BigDecimal getLocalTourComponentTotal() { return localTourComponentTotal; }
    public void setLocalTourComponentTotal(BigDecimal localTourComponentTotal) { this.localTourComponentTotal = localTourComponentTotal; }

    public BigDecimal getAccommodationComponentTotal() { return accommodationComponentTotal; }
    public void setAccommodationComponentTotal(BigDecimal accommodationComponentTotal) { this.accommodationComponentTotal = accommodationComponentTotal; }

    public BigDecimal getDaComponentTotal() { return daComponentTotal; }
    public void setDaComponentTotal(BigDecimal daComponentTotal) { this.daComponentTotal = daComponentTotal; }

    public BigDecimal getGrandTotal() { return grandTotal; }
    public void setGrandTotal(BigDecimal grandTotal) { this.grandTotal = grandTotal; }

    public boolean isHasIncompleteInput() { return hasIncompleteInput; }
    public void setHasIncompleteInput(boolean hasIncompleteInput) { this.hasIncompleteInput = hasIncompleteInput; }

    public boolean isHasPolicyConfigurationGap() { return hasPolicyConfigurationGap; }
    public void setHasPolicyConfigurationGap(boolean hasPolicyConfigurationGap) { this.hasPolicyConfigurationGap = hasPolicyConfigurationGap; }

    public boolean isHasNonAdmissibleItem() { return hasNonAdmissibleItem; }
    public void setHasNonAdmissibleItem(boolean hasNonAdmissibleItem) { this.hasNonAdmissibleItem = hasNonAdmissibleItem; }

    public boolean isHasAmountDeferredToTa3() { return hasAmountDeferredToTa3; }
    public void setHasAmountDeferredToTa3(boolean hasAmountDeferredToTa3) { this.hasAmountDeferredToTa3 = hasAmountDeferredToTa3; }

    public String getJourneyEligibilityDetail() { return journeyEligibilityDetail; }
    public void setJourneyEligibilityDetail(String journeyEligibilityDetail) { this.journeyEligibilityDetail = journeyEligibilityDetail; }

    public String getRoadLocalTourDetail() { return roadLocalTourDetail; }
    public void setRoadLocalTourDetail(String roadLocalTourDetail) { this.roadLocalTourDetail = roadLocalTourDetail; }

    public String getAccommodationDetail() { return accommodationDetail; }
    public void setAccommodationDetail(String accommodationDetail) { this.accommodationDetail = accommodationDetail; }

    public String getDayWiseDaDetail() { return dayWiseDaDetail; }
    public void setDayWiseDaDetail(String dayWiseDaDetail) { this.dayWiseDaDetail = dayWiseDaDetail; }

    public String getEmployeeContextSnapshot() { return employeeContextSnapshot; }
    public void setEmployeeContextSnapshot(String employeeContextSnapshot) { this.employeeContextSnapshot = employeeContextSnapshot; }

    public String getSourceFactSnapshot() { return sourceFactSnapshot; }
    public void setSourceFactSnapshot(String sourceFactSnapshot) { this.sourceFactSnapshot = sourceFactSnapshot; }

    public String getWarningsAndGaps() { return warningsAndGaps; }
    public void setWarningsAndGaps(String warningsAndGaps) { this.warningsAndGaps = warningsAndGaps; }

    public Instant getCreatedAt() { return createdAt; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}
