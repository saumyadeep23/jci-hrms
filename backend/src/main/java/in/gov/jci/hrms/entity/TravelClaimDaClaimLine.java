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
 * TA3: the employee-claimed DA amount for one tour date. TA2's {@code day_wise_da_detail} is a purely
 * system-computed eligibility figure (fixed amount or ceiling) - it never captures what the employee
 * actually claims, so this is the employee-entered counterpart, one row per claim per tour date.
 *
 * <p>{@code calculationSnapshotId} is informational only (the latest TA2 snapshot in effect when this
 * line was entered/updated) - the above-ceiling gate ({@code TravelClaimAboveCeilingService}) always
 * re-evaluates against the CURRENT latest snapshot, never against this stored reference.
 */
@Entity
@Table(name = "travel_claim_da_claim_lines")
public class TravelClaimDaClaimLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @Column(name = "tour_date", nullable = false)
    private LocalDate tourDate;

    @Column(name = "claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "calculation_snapshot_id")
    private Long calculationSnapshotId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public TravelClaimDaClaimLine() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public LocalDate getTourDate() { return tourDate; }
    public void setTourDate(LocalDate tourDate) { this.tourDate = tourDate; }

    public BigDecimal getClaimedAmount() { return claimedAmount; }
    public void setClaimedAmount(BigDecimal claimedAmount) { this.claimedAmount = claimedAmount; }

    public Long getCalculationSnapshotId() { return calculationSnapshotId; }
    public void setCalculationSnapshotId(Long calculationSnapshotId) { this.calculationSnapshotId = calculationSnapshotId; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
