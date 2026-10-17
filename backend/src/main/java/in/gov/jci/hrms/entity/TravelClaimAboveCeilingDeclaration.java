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

/**
 * TA3: a persisted employee declaration that one claimed amount (a journey/road leg's
 * {@code fareAmount}, an overnight stay's {@code claimedAmount}, or a DA claim line's
 * {@code claimedAmount}) exceeds the TA2-resolved ceiling/eligible amount for that same item, pinned
 * to the exact {@link TravelClaimCalculationSnapshot} version in effect when declared. Never created
 * by the system - {@code TravelClaimAboveCeilingService} only accepts a declaration that matches a
 * currently-real exceedance against the latest snapshot; it never silently caps, discards, or
 * approves an above-ceiling amount. {@code status} starts {@code PENDING_HR_BILL_VERIFICATION} -
 * verification itself belongs to a later phase (TA4).
 */
@Entity
@Table(name = "travel_claim_above_ceiling_declarations")
public class TravelClaimAboveCeilingDeclaration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calculation_snapshot_id", nullable = false)
    private TravelClaimCalculationSnapshot calculationSnapshot;

    /** JOURNEY_LEG, ROAD_LEG, ACCOMMODATION_STAY, or DA_DATE. */
    @Column(name = "component_type", nullable = false, length = 20)
    private String componentType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "leg_id")
    private TravelClaimJourneyLeg leg;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stay_id")
    private TravelClaimOvernightStay stay;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "da_claim_line_id")
    private TravelClaimDaClaimLine daClaimLine;

    @Column(name = "tour_date")
    private LocalDate tourDate;

    @Column(name = "claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "ceiling_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal ceilingAmount;

    @Column(name = "reason", nullable = false)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supporting_document_id", nullable = false)
    private TravelClaimDocument supportingDocument;

    /** PENDING_HR_BILL_VERIFICATION, VERIFIED, or REJECTED. */
    @Column(name = "status", nullable = false, length = 30)
    private String status = "PENDING_HR_BILL_VERIFICATION";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "declared_by_employee_id", nullable = false)
    private Employee declaredBy;

    @Column(name = "declared_at", nullable = false, updatable = false)
    private Instant declaredAt = Instant.now();

    public TravelClaimAboveCeilingDeclaration() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public TravelClaimCalculationSnapshot getCalculationSnapshot() { return calculationSnapshot; }
    public void setCalculationSnapshot(TravelClaimCalculationSnapshot calculationSnapshot) { this.calculationSnapshot = calculationSnapshot; }

    public String getComponentType() { return componentType; }
    public void setComponentType(String componentType) { this.componentType = componentType; }

    public TravelClaimJourneyLeg getLeg() { return leg; }
    public void setLeg(TravelClaimJourneyLeg leg) { this.leg = leg; }

    public TravelClaimOvernightStay getStay() { return stay; }
    public void setStay(TravelClaimOvernightStay stay) { this.stay = stay; }

    public TravelClaimDaClaimLine getDaClaimLine() { return daClaimLine; }
    public void setDaClaimLine(TravelClaimDaClaimLine daClaimLine) { this.daClaimLine = daClaimLine; }

    public LocalDate getTourDate() { return tourDate; }
    public void setTourDate(LocalDate tourDate) { this.tourDate = tourDate; }

    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public void setClaimedAmount(BigDecimal claimedAmount) { this.claimedAmount = claimedAmount; }

    public BigDecimal getCeilingAmount() { return ceilingAmount; }
    public void setCeilingAmount(BigDecimal ceilingAmount) { this.ceilingAmount = ceilingAmount; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public TravelClaimDocument getSupportingDocument() { return supportingDocument; }
    public void setSupportingDocument(TravelClaimDocument supportingDocument) { this.supportingDocument = supportingDocument; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Employee getDeclaredBy() { return declaredBy; }
    public void setDeclaredBy(Employee declaredBy) { this.declaredBy = declaredBy; }

    public Instant getDeclaredAt() { return declaredAt; }
}
