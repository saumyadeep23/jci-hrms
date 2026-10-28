package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * The single authoritative reservation for one liability ({@code sourceType}/{@code sourceId}),
 * enforced by {@code uq_remittance_allocation_reserved} (a partial unique index WHERE status =
 * 'RESERVED', V273). Survives retry - a retry reuses this same row (nothing here changes except
 * possibly which {@link RemittanceItem} is current, though in this design the item itself is also
 * stable and never replaced). {@link #release} is terminal and restricted to the preconditions
 * enforced by {@code RemittanceService.releaseAllocation} (pre-submission, or evidence-backed FAILED
 * with no open duplicate-payment exception) - a RELEASED row is never reused by any code path; a
 * genuinely new future attempt to pay the same liability requires a brand-new row.
 */
@Entity
@Table(name = "remittance_allocations")
public class RemittanceAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_type", nullable = false, updatable = false, length = 40)
    private String sourceType;

    @Column(name = "source_id", nullable = false, updatable = false)
    private Long sourceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RemittanceAllocationStatus status = RemittanceAllocationStatus.RESERVED;

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "released_by")
    private Employee releasedBy;

    @Column(name = "released_reason", columnDefinition = "TEXT")
    private String releasedReason;

    protected RemittanceAllocation() {
    }

    public RemittanceAllocation(String sourceType, Long sourceId) {
        this.sourceType = sourceType;
        this.sourceId = sourceId;
    }

    public Long getId() { return id; }
    public String getSourceType() { return sourceType; }
    public Long getSourceId() { return sourceId; }
    public RemittanceAllocationStatus getStatus() { return status; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Instant getReleasedAt() { return releasedAt; }
    public String getReleasedReason() { return releasedReason; }

    public void release(Employee by, String reason) {
        this.status = RemittanceAllocationStatus.RELEASED;
        this.releasedAt = Instant.now();
        this.releasedBy = by;
        this.releasedReason = reason;
    }
}
