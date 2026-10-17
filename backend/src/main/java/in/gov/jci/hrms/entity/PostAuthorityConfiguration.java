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
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * An approved, effective-dated post-based authority configuration: which sanctioned
 * {@link PostMaster} seat carries a given {@link PostAuthorityType} for a given scope.
 *
 * <p>Created inside the approval transaction of a CREATE {@link PostAuthorityConfigurationRequest}.
 * Deassignment never deletes this row - the approval transaction of a DEASSIGN request only
 * sets {@code effectiveTo}, closing the open-ended period. Full history is preserved.
 *
 * <p>The authority HOLDER is not stored here - {@code PostAuthorityResolver} derives it from
 * {@code post_incumbency} against {@code post}, as of the resolution business date.
 *
 * <p>DB-level invariants (V147): exactly the scope column(s) valid for {@code authorityType} are
 * populated (ck_authority_config_scope), and at most one open-ended row exists per relevant scope
 * key (per-type partial unique indexes - see the migration).
 */
@Entity
@Table(name = "post_authority_configuration")
public class PostAuthorityConfiguration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_type", nullable = false, length = 30)
    private PostAuthorityType authorityType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "regional_office_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre dpc;

    @Column(name = "hod_precedence")
    private Integer hodPrecedence;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "source_reference", nullable = false, length = 200)
    private String sourceReference;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id")
    private PostAuthorityConfigurationRequest request;

    /** The DEASSIGN request that end-dated this row, if any. Null while still open-ended. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deassigned_by_request_id")
    private PostAuthorityConfigurationRequest deassignedByRequest;

    @Column(name = "approved_by", nullable = false, length = 100)
    private String approvedBy;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected PostAuthorityConfiguration() {
    }

    public PostAuthorityConfiguration(PostMaster post, PostAuthorityType authorityType,
                                       Department department, RegionalOffice regionalOffice, DepartmentalPurchaseCentre dpc,
                                       Integer hodPrecedence, LocalDate effectiveFrom,
                                       String sourceReference, String remarks,
                                       PostAuthorityConfigurationRequest request, String approvedBy) {
        this.post = post;
        this.authorityType = authorityType;
        this.department = department;
        this.regionalOffice = regionalOffice;
        this.dpc = dpc;
        this.hodPrecedence = hodPrecedence;
        this.effectiveFrom = effectiveFrom;
        this.sourceReference = sourceReference;
        this.remarks = remarks;
        this.request = request;
        this.approvedBy = approvedBy;
        this.approvedAt = Instant.now();
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public PostAuthorityType getAuthorityType() { return authorityType; }
    public Department getDepartment() { return department; }
    public RegionalOffice getRegionalOffice() { return regionalOffice; }
    public DepartmentalPurchaseCentre getDpc() { return dpc; }
    public Integer getHodPrecedence() { return hodPrecedence; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public String getSourceReference() { return sourceReference; }
    public String getRemarks() { return remarks; }
    public PostAuthorityConfigurationRequest getRequest() { return request; }
    public PostAuthorityConfigurationRequest getDeassignedByRequest() { return deassignedByRequest; }
    public void setDeassignedByRequest(PostAuthorityConfigurationRequest deassignedByRequest) { this.deassignedByRequest = deassignedByRequest; }
    public String getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }

    /** True as of {@code date} if not deassigned and the date falls within [effectiveFrom, effectiveTo]. */
    public boolean isEffectiveOn(LocalDate date) {
        return deletedAt == null
                && !effectiveFrom.isAfter(date)
                && (effectiveTo == null || !effectiveTo.isBefore(date));
    }
}
