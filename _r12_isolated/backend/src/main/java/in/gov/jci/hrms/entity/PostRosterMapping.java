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
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * An approved, effective-dated DoPT reservation-roster mapping for a sanctioned seat.
 *
 * <p>Created inside the approval transaction of a {@link PostRosterMappingRequest}.
 * The prior open-ended mapping (effective_to IS NULL) is closed by setting its
 * effective_to = new_effective_from - 1 day before this row is inserted.
 *
 * <p>A partial unique index (V144) enforces at most one open-ended (effective_to IS NULL,
 * deleted_at IS NULL) mapping per post_id, complementing the service-layer check.
 *
 * <p>Roster values are externally verified; no calculation, auto-allocation, or rotation
 * logic is performed by the system.
 */
@Entity
@Table(name = "post_roster_mappings")
public class PostRosterMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id")
    private PostRosterMappingRequest request;

    @Column(name = "roster_category", nullable = false, length = 10)
    private String rosterCategory;

    @Column(name = "roster_point_reference", nullable = false, length = 20)
    private String rosterPointReference;

    @Column(name = "liaison_officer_reference", nullable = false, length = 200)
    private String liaisonOfficerReference;

    @Column(name = "liaison_officer_employee_id")
    private Long liaisonOfficerEmployeeId;

    @Column(name = "verified_on", nullable = false)
    private LocalDate verifiedOn;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "source_order_reference", nullable = false, length = 200)
    private String sourceOrderReference;

    @Column(name = "source_order_date", nullable = false)
    private LocalDate sourceOrderDate;

    @Column(name = "approved_by", nullable = false, length = 100)
    private String approvedBy;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected PostRosterMapping() {
    }

    public PostRosterMapping(PostMaster post, PostRosterMappingRequest request,
                              String rosterCategory, String rosterPointReference,
                              String liaisonOfficerReference, Long liaisonOfficerEmployeeId,
                              LocalDate verifiedOn, LocalDate effectiveFrom,
                              String sourceOrderReference, LocalDate sourceOrderDate,
                              String approvedBy) {
        this.post = post;
        this.request = request;
        this.rosterCategory = rosterCategory;
        this.rosterPointReference = rosterPointReference;
        this.liaisonOfficerReference = liaisonOfficerReference;
        this.liaisonOfficerEmployeeId = liaisonOfficerEmployeeId;
        this.verifiedOn = verifiedOn;
        this.effectiveFrom = effectiveFrom;
        this.sourceOrderReference = sourceOrderReference;
        this.sourceOrderDate = sourceOrderDate;
        this.approvedBy = approvedBy;
        this.approvedAt = Instant.now();
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public PostRosterMappingRequest getRequest() { return request; }
    public String getRosterCategory() { return rosterCategory; }
    public String getRosterPointReference() { return rosterPointReference; }
    public String getLiaisonOfficerReference() { return liaisonOfficerReference; }
    public Long getLiaisonOfficerEmployeeId() { return liaisonOfficerEmployeeId; }
    public LocalDate getVerifiedOn() { return verifiedOn; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public String getSourceOrderReference() { return sourceOrderReference; }
    public LocalDate getSourceOrderDate() { return sourceOrderDate; }
    public String getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
}
