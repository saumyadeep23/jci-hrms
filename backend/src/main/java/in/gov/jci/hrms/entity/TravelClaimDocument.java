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

/**
 * TA3: links one already-uploaded {@link EmployeeDocument} to a {@link TravelClaim} as evidence of
 * a specific {@code category} (tour/prior approval, Air/Rail/Road ticket, accommodation bill, local
 * conveyance receipt, above-ceiling justification, or other). Reuses {@code EmployeeDocument} and its
 * existing storage/upload mechanism - this row is only a link, never a parallel document store.
 *
 * <p>Optionally pins exactly one {@link TravelClaimJourneyLeg} or one {@link TravelClaimOvernightStay}
 * (never both - {@code ck_travel_claim_document_single_anchor}), for per-leg/per-stay mandatory-document
 * matching; a claim-level document (prior approval, above-ceiling justification, other) pins neither.
 */
@Entity
@Table(name = "travel_claim_documents")
public class TravelClaimDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private TravelClaim claim;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_document_id", nullable = false)
    private EmployeeDocument employeeDocument;

    /** TOUR_PRIOR_APPROVAL, AIR_TICKET, RAIL_TICKET, ROAD_TICKET, ACCOMMODATION_BILL,
     * LOCAL_CONVEYANCE_RECEIPT, ABOVE_CEILING_JUSTIFICATION, or OTHER. */
    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "leg_id")
    private TravelClaimJourneyLeg leg;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stay_id")
    private TravelClaimOvernightStay stay;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by_employee_id", nullable = false)
    private Employee uploadedBy;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt = Instant.now();

    public TravelClaimDocument() {}

    public Long getId() { return id; }

    public TravelClaim getClaim() { return claim; }
    public void setClaim(TravelClaim claim) { this.claim = claim; }

    public EmployeeDocument getEmployeeDocument() { return employeeDocument; }
    public void setEmployeeDocument(EmployeeDocument employeeDocument) { this.employeeDocument = employeeDocument; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public TravelClaimJourneyLeg getLeg() { return leg; }
    public void setLeg(TravelClaimJourneyLeg leg) { this.leg = leg; }

    public TravelClaimOvernightStay getStay() { return stay; }
    public void setStay(TravelClaimOvernightStay stay) { this.stay = stay; }

    public Employee getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(Employee uploadedBy) { this.uploadedBy = uploadedBy; }

    public Instant getUploadedAt() { return uploadedAt; }
}
