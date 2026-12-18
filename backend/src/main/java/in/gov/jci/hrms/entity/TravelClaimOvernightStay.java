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
import java.time.LocalDateTime;

/**
 * One entry of the Overnight Stay Intimation register (Step 1B) - required for every overnight
 * stay during the approved tour period. Full accommodation-reimbursement admissibility (tour
 * period + journey-timeline linkage + intimation + uploaded bill) is assessed in a later phase
 * once the eligibility engine and document pipeline exist; this entity captures the data and
 * enforces the structural checks available today (tour-period bounds, numberOfNights
 * consistency). Document linkage (hotel/accommodation bill) is added once the upload pipeline is
 * wired in.
 */
@Entity
@Table(name = "travel_claim_overnight_stays")
public class TravelClaimOvernightStay {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(name = "stay_date", nullable = false)
    private LocalDate stayDate;

    @Column(name = "city_or_location", nullable = false, length = 300)
    private String cityOrLocation;

    @Column(name = "hotel_or_guest_house_name", length = 300)
    private String hotelOrGuestHouseName;

    @Column(name = "check_in_date_time", nullable = false)
    private LocalDateTime checkInDateTime;

    @Column(name = "check_out_date_time", nullable = false)
    private LocalDateTime checkOutDateTime;

    @Column(name = "number_of_nights", nullable = false)
    private Integer numberOfNights;

    /** HOTEL, GUEST_HOUSE, OFFICIAL_ACCOMMODATION, or OTHER. */
    @Column(name = "accommodation_type", nullable = false, length = 30)
    private String accommodationType;

    @Column(name = "intimation_reference", length = 100)
    private String intimationReference;

    /**
     * TA3: the actual accommodation bill amount, which TA1 never captured (it only recorded
     * dates/nights/type). Used by the above-ceiling gate ({@code TravelClaimAboveCeilingService})
     * against TA2's resolved per-night accommodation ceiling. Nullable - not every stay has a bill
     * yet, and TA2's CEILING-basis admissibility does not depend on it.
     */
    @Column(name = "claimed_amount", precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "out_of_tour_exception", nullable = false)
    private boolean outOfTourException = false;

    @Column(name = "out_of_tour_exception_reason")
    private String outOfTourExceptionReason;

    @Column(name = "remarks")
    private String remarks;

    /**
     * X_CITY/OTHERS - the outstation/tour location this stay pertains to for DA/accommodation
     * purposes. Nullable at the DB level; required by {@code TravelClaimCalculationService} before
     * TA2 calculation. Never inferred from {@code cityOrLocation} (free text).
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

    @Column(name = "office_arranged", nullable = false)
    private boolean officeArranged;
    public boolean isOfficeArranged() { return officeArranged; }
    public void setOfficeArranged(boolean value) { officeArranged = value; }
    public boolean isOfficeProvided() { return officeArranged || "OFFICIAL_ACCOMMODATION".equals(accommodationType); }

    public TravelClaimOvernightStay() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public Integer getSequenceNo() { return sequenceNo; }
    public void setSequenceNo(Integer sequenceNo) { this.sequenceNo = sequenceNo; }

    public LocalDate getStayDate() { return stayDate; }
    public void setStayDate(LocalDate stayDate) { this.stayDate = stayDate; }

    public String getCityOrLocation() { return cityOrLocation; }
    public void setCityOrLocation(String cityOrLocation) { this.cityOrLocation = cityOrLocation; }

    public String getHotelOrGuestHouseName() { return hotelOrGuestHouseName; }
    public void setHotelOrGuestHouseName(String hotelOrGuestHouseName) { this.hotelOrGuestHouseName = hotelOrGuestHouseName; }

    public LocalDateTime getCheckInDateTime() { return checkInDateTime; }
    public void setCheckInDateTime(LocalDateTime checkInDateTime) { this.checkInDateTime = checkInDateTime; }

    public LocalDateTime getCheckOutDateTime() { return checkOutDateTime; }
    public void setCheckOutDateTime(LocalDateTime checkOutDateTime) { this.checkOutDateTime = checkOutDateTime; }

    public Integer getNumberOfNights() { return numberOfNights; }
    public void setNumberOfNights(Integer numberOfNights) { this.numberOfNights = numberOfNights; }

    public String getAccommodationType() { return accommodationType; }
    public void setAccommodationType(String accommodationType) { this.accommodationType = accommodationType; }

    public String getIntimationReference() { return intimationReference; }
    public void setIntimationReference(String intimationReference) { this.intimationReference = intimationReference; }

    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public void setClaimedAmount(BigDecimal claimedAmount) { this.claimedAmount = claimedAmount; }

    public boolean isOutOfTourException() { return outOfTourException; }
    public void setOutOfTourException(boolean outOfTourException) { this.outOfTourException = outOfTourException; }

    public String getOutOfTourExceptionReason() { return outOfTourExceptionReason; }
    public void setOutOfTourExceptionReason(String outOfTourExceptionReason) { this.outOfTourExceptionReason = outOfTourExceptionReason; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public String getTourLocationCityCategory() { return tourLocationCityCategory; }
    public void setTourLocationCityCategory(String tourLocationCityCategory) { this.tourLocationCityCategory = tourLocationCityCategory; }
    public TravelClaimTourLocation getTourLocation() { return tourLocation; }
    public void setTourLocation(TravelClaimTourLocation tourLocation) { this.tourLocation = tourLocation; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
