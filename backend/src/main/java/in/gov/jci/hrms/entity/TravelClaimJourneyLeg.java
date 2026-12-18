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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * One entry of the Journey Event Log (Step 1A) - a repeatable travel-leg register based on the
 * existing TA bill format. One {@link TravelClaim} has 1:N legs, ordered by {@code sequenceNo}.
 *
 * <p>{@code outOfTourException}/{@code outOfTourExceptionReason} record an authorised exception
 * when a leg falls outside the claim's approved tour period - the normal case is a hard
 * validation failure in {@code TravelClaimJourneyLegService}, per the spec's "unless an
 * authorised exception is recorded" allowance. Document linkage (ticket/boarding pass/conveyance
 * proof) is added in a later phase once the upload pipeline is wired in.
 */
@Entity
@Table(name = "travel_claim_journey_legs")
public class TravelClaimJourneyLeg {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(name = "departure_station", nullable = false, length = 300)
    private String departureStation;

    @Column(name = "departure_date", nullable = false)
    private LocalDate departureDate;

    @Column(name = "departure_time")
    private LocalTime departureTime;

    @Column(name = "arrival_station", nullable = false, length = 300)
    private String arrivalStation;

    @Column(name = "arrival_date", nullable = false)
    private LocalDate arrivalDate;

    @Column(name = "arrival_time")
    private LocalTime arrivalTime;

    /** Kind of journey performed: AIR, RAIL, ROAD, or WATER. OFFICE_ARRANGED is retained only on legacy rows. */
    @Column(name = "journey_mode", nullable = false, length = 20)
    private String journeyMode;

    @Column(name = "travel_class", length = 100)
    private String travelClass;

    @Column(name = "distance_km", precision = 10, scale = 2)
    private BigDecimal distanceKm;

    @Column(name = "ticket_or_receipt_number", length = 100)
    private String ticketOrReceiptNumber;

    @Column(name = "fare_amount", precision = 12, scale = 2)
    private BigDecimal fareAmount;

    @Column(name = "ordinary_road_mileage_rate", precision = 10, scale = 2)
    private BigDecimal ordinaryRoadMileageRate;

    @Column(name = "admissible_road_mileage_rate", precision = 10, scale = 2)
    private BigDecimal admissibleRoadMileageRate;

    /** Whether the place is connected by rail - null when not yet assessed. */
    @Column(name = "rail_connected")
    private Boolean railConnected;

    @Column(name = "office_arranged", nullable = false)
    private boolean officeArranged = false;

    /** Required when the fare is zero/non-reimbursable or the leg is office-arranged. */
    @Column(name = "non_reimbursable_reason")
    private String nonReimbursableReason;

    @Column(name = "out_of_tour_exception", nullable = false)
    private boolean outOfTourException = false;

    @Column(name = "out_of_tour_exception_reason")
    private String outOfTourExceptionReason;

    @Column(name = "purpose")
    private String purpose;

    @Column(name = "remarks")
    private String remarks;

    /**
     * TA2 structured facts (added for the shared TA/DA policy engine - plain factual captures, never
     * a {@code tada_*} FK or a policy-calculated value, so TA1 stays independent of policy masters).
     * Nullable at the DB level (existing draft legs predate these columns); completeness is enforced
     * by {@code TravelClaimCalculationService} before a leg is usable in TA2 calculation, not here.
     */

    /** LOCAL_TOUR or OUTSTATION - approval-backed, never inferred from overnight-stay presence. One
     * tour nature per calendar day is enforced by {@code TravelClaimJourneyLegService} at save time. */
    @Column(name = "tour_nature", length = 20)
    private String tourNature;

    /** Feeds {@code tada_journey_entitlement.travel_category} (e.g. STANDARD/CONVENTIONAL/CHAIR_CAR). */
    @Column(name = "travel_category", length = 30)
    private String travelCategory;

    /** Feeds {@code tada_road_entitlement.vehicle_type} (e.g. AUTO/TAXI) when journeyMode is ROAD. */
    @Column(name = "road_vehicle_type", length = 30)
    private String roadVehicleType;

    /**
     * TA3: persists the employee portal's "Self vehicle" checkbox - the employee's own declaration
     * that this ROAD leg is a self-owned Bike/Car mileage claim (so no Road ticket/fare evidence is
     * required, {@code TravelClaimDocumentService}). Fail-closed default FALSE. Deliberately NOT
     * derived from {@code roadVehicleType} (free text matched against live {@code tada_road_entitlement}
     * master data) - {@code TravelClaimJourneyLegService} only validates consistency between the two,
     * it never infers one from the other.
     */
    @Column(name = "self_vehicle_mileage_claim", nullable = false)
    private boolean selfVehicleMileageClaim = false;

    /**
     * X_CITY/OTHERS - the outstation/tour location this leg pertains to for DA/accommodation
     * purposes. NOT simply this leg's arrival station: on a return leg, the DA-relevant city is the
     * outstation location being departed, so it carries the same category as the preceding outbound
     * leg/stay. Never inferred from the free-text departure/arrival station fields.
     */
    @Column(name = "tour_location_city_category", length = 20)
    private String tourLocationCityCategory;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tour_location_id")
    private TravelClaimTourLocation tourLocation;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "actual_fare_claim", nullable = false)
    private boolean actualFareClaim;
    public boolean isActualFareClaim() { return actualFareClaim; }
    public void setActualFareClaim(boolean value) { actualFareClaim = value; }
    public TravelClaimJourneyLeg() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public Integer getSequenceNo() { return sequenceNo; }
    public void setSequenceNo(Integer sequenceNo) { this.sequenceNo = sequenceNo; }

    public String getDepartureStation() { return departureStation; }
    public void setDepartureStation(String departureStation) { this.departureStation = departureStation; }

    public LocalDate getDepartureDate() { return departureDate; }
    public void setDepartureDate(LocalDate departureDate) { this.departureDate = departureDate; }

    public LocalTime getDepartureTime() { return departureTime; }
    public void setDepartureTime(LocalTime departureTime) { this.departureTime = departureTime; }

    public String getArrivalStation() { return arrivalStation; }
    public void setArrivalStation(String arrivalStation) { this.arrivalStation = arrivalStation; }

    public LocalDate getArrivalDate() { return arrivalDate; }
    public void setArrivalDate(LocalDate arrivalDate) { this.arrivalDate = arrivalDate; }

    public LocalTime getArrivalTime() { return arrivalTime; }
    public void setArrivalTime(LocalTime arrivalTime) { this.arrivalTime = arrivalTime; }

    public String getJourneyMode() { return journeyMode; }
    public void setJourneyMode(String journeyMode) { this.journeyMode = journeyMode; }

    public String getTravelClass() { return travelClass; }
    public void setTravelClass(String travelClass) { this.travelClass = travelClass; }

    public BigDecimal getDistanceKm() { return distanceKm; }
    public void setDistanceKm(BigDecimal distanceKm) { this.distanceKm = distanceKm; }

    public String getTicketOrReceiptNumber() { return ticketOrReceiptNumber; }
    public void setTicketOrReceiptNumber(String ticketOrReceiptNumber) { this.ticketOrReceiptNumber = ticketOrReceiptNumber; }

    public BigDecimal getFareAmount() { return fareAmount; }
    public void setFareAmount(BigDecimal fareAmount) { this.fareAmount = fareAmount; }

    public BigDecimal getOrdinaryRoadMileageRate() { return ordinaryRoadMileageRate; }
    public void setOrdinaryRoadMileageRate(BigDecimal ordinaryRoadMileageRate) { this.ordinaryRoadMileageRate = ordinaryRoadMileageRate; }

    public BigDecimal getAdmissibleRoadMileageRate() { return admissibleRoadMileageRate; }
    public void setAdmissibleRoadMileageRate(BigDecimal admissibleRoadMileageRate) { this.admissibleRoadMileageRate = admissibleRoadMileageRate; }

    public Boolean getRailConnected() { return railConnected; }
    public void setRailConnected(Boolean railConnected) { this.railConnected = railConnected; }

    public boolean isOfficeArranged() { return officeArranged; }
    public void setOfficeArranged(boolean officeArranged) { this.officeArranged = officeArranged; }

    public String getNonReimbursableReason() { return nonReimbursableReason; }
    public void setNonReimbursableReason(String nonReimbursableReason) { this.nonReimbursableReason = nonReimbursableReason; }

    public boolean isOutOfTourException() { return outOfTourException; }
    public void setOutOfTourException(boolean outOfTourException) { this.outOfTourException = outOfTourException; }

    public String getOutOfTourExceptionReason() { return outOfTourExceptionReason; }
    public void setOutOfTourExceptionReason(String outOfTourExceptionReason) { this.outOfTourExceptionReason = outOfTourExceptionReason; }

    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public String getTourNature() { return tourNature; }
    public void setTourNature(String tourNature) { this.tourNature = tourNature; }

    public String getTravelCategory() { return travelCategory; }
    public void setTravelCategory(String travelCategory) { this.travelCategory = travelCategory; }

    public String getRoadVehicleType() { return roadVehicleType; }
    public void setRoadVehicleType(String roadVehicleType) { this.roadVehicleType = roadVehicleType; }

    public boolean isSelfVehicleMileageClaim() { return selfVehicleMileageClaim; }
    public void setSelfVehicleMileageClaim(boolean selfVehicleMileageClaim) { this.selfVehicleMileageClaim = selfVehicleMileageClaim; }

    public String getTourLocationCityCategory() { return tourLocationCityCategory; }
    public void setTourLocationCityCategory(String tourLocationCityCategory) { this.tourLocationCityCategory = tourLocationCityCategory; }
    public TravelClaimTourLocation getTourLocation() { return tourLocation; }
    public void setTourLocation(TravelClaimTourLocation tourLocation) { this.tourLocation = tourLocation; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
