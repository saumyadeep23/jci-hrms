package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Header for one sanctioned arrear order being entered into the Arrear Bill Ledger (manual-entry
 * maker-checker ledger - see V205's migration comment and {@link ArrearBillType}). One batch
 * covers one source order and can carry many {@link ArrearBillLine}s (one per affected employee).
 */
@Entity
@Table(name = "arrear_bill_batches")
@EntityListeners(AuditableEntityListener.class)
public class ArrearBillBatch implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "arrear_type", nullable = false, length = 40)
    private ArrearBillType arrearType;

    @Column(name = "source_order_ref", nullable = false, length = 100)
    private String sourceOrderRef;

    @Column(name = "source_order_date", nullable = false)
    private LocalDate sourceOrderDate;

    @Column(name = "retro_period_from")
    private LocalDate retroPeriodFrom;

    @Column(name = "retro_period_to")
    private LocalDate retroPeriodTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ArrearBillBatchStatus status = ArrearBillBatchStatus.DRAFT;

    @Column(length = 1000)
    private String remarks;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prepared_by", nullable = false, updatable = false)
    private Employee preparedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verified_by")
    private Employee verifiedBy;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finalized_by")
    private Employee finalizedBy;

    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected ArrearBillBatch() {
    }

    public ArrearBillBatch(ArrearBillType arrearType, String sourceOrderRef, LocalDate sourceOrderDate,
                            LocalDate retroPeriodFrom, LocalDate retroPeriodTo, Employee preparedBy) {
        this.arrearType = arrearType;
        this.sourceOrderRef = sourceOrderRef;
        this.sourceOrderDate = sourceOrderDate;
        this.retroPeriodFrom = retroPeriodFrom;
        this.retroPeriodTo = retroPeriodTo;
        this.preparedBy = preparedBy;
    }

    public Long getId() { return id; }
    public ArrearBillType getArrearType() { return arrearType; }
    public String getSourceOrderRef() { return sourceOrderRef; }
    public LocalDate getSourceOrderDate() { return sourceOrderDate; }
    public LocalDate getRetroPeriodFrom() { return retroPeriodFrom; }
    public LocalDate getRetroPeriodTo() { return retroPeriodTo; }
    public ArrearBillBatchStatus getStatus() { return status; }
    public String getRemarks() { return remarks; }
    public Employee getPreparedBy() { return preparedBy; }
    public Employee getVerifiedBy() { return verifiedBy; }
    public Employee getFinalizedBy() { return finalizedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setRemarks(String remarks) { this.remarks = remarks; }

    public void markVerified(Employee verifier) {
        this.verifiedBy = verifier;
        this.verifiedAt = Instant.now();
        this.status = ArrearBillBatchStatus.HR_VERIFIED;
    }

    public void markFinalized(Employee finalizer) {
        this.finalizedBy = finalizer;
        this.finalizedAt = Instant.now();
        this.status = ArrearBillBatchStatus.HR_FINALIZED;
    }

    public void markRouted() { this.status = ArrearBillBatchStatus.ROUTED; }

    public void reject() { this.status = ArrearBillBatchStatus.REJECTED; }

    public void cancel() { this.status = ArrearBillBatchStatus.CANCELLED; }

    @Override
    public String auditEntityName() { return "ArrearBillBatch"; }

    @Override
    public Long auditEntityId() { return id; }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("arrearType", arrearType);
        snapshot.put("sourceOrderRef", sourceOrderRef);
        snapshot.put("sourceOrderDate", sourceOrderDate);
        snapshot.put("status", status);
        snapshot.put("preparedById", preparedBy != null ? preparedBy.getId() : null);
        snapshot.put("verifiedById", verifiedBy != null ? verifiedBy.getId() : null);
        snapshot.put("finalizedById", finalizedBy != null ? finalizedBy.getId() : null);
        return snapshot;
    }
}
