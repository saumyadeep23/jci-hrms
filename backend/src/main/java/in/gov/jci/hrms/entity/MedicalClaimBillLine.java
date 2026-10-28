package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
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
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MED-3: one itemized bill line on the new employee-portal {@link MedicalClaim} flow. {@code category}
 * deliberately reuses {@link MedicalRateCategory} (not the legacy {@link ExpenseType} on
 * {@link MedicalClaimItem}) so MED-4's admissibility engine can join a line directly against
 * {@code medical_rate_masters} by (category, itemCode, grade) with no translation layer. Editable only
 * while the owning claim is DRAFT - enforced by {@code MedicalClaimBillLineService}, not here.
 */
@Entity
@Table(name = "medical_claim_bill_lines")
@EntityListeners(AuditableEntityListener.class)
public class MedicalClaimBillLine implements Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 20)
    private MedicalRateCategory category;

    @Column(name = "item_code", length = 50)
    private String itemCode;

    @Column(name = "item_name", nullable = false, length = 200)
    private String itemName;

    @Column(name = "provider_name", length = 200)
    private String providerName;

    @Column(name = "service_date")
    private LocalDate serviceDate;

    @Column(name = "claimed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal claimedAmount;

    @Column(name = "quantity", precision = 10, scale = 2)
    private BigDecimal quantity;

    @Column(name = "unit", length = 30)
    private String unit;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    /** MED-12A: which generation line (if any) this was materialized from - null for employee-added lines. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_generation_line_id")
    private MedicalClaimDraftGenerationLine sourceGenerationLine;

    /** MED-12A: copied from the source generation line at materialization time; null for employee-added lines.
     * Unique per (claim, key) at the DB level - see V277's ux_medical_claim_bill_lines_identity. */
    @Column(name = "expense_identity_key", length = 80)
    private String expenseIdentityKey;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MedicalClaimBillLine() {
    }

    public MedicalClaimBillLine(MedicalClaim claim, MedicalRateCategory category, String itemName, BigDecimal claimedAmount) {
        this.claim = claim;
        this.category = category;
        this.itemName = itemName;
        this.claimedAmount = claimedAmount;
    }

    public Long getId() {
        return id;
    }

    public MedicalClaim getClaim() {
        return claim;
    }

    public MedicalRateCategory getCategory() {
        return category;
    }

    public void setCategory(MedicalRateCategory category) {
        this.category = category;
    }

    public String getItemCode() {
        return itemCode;
    }

    public void setItemCode(String itemCode) {
        this.itemCode = itemCode;
    }

    public String getItemName() {
        return itemName;
    }

    public void setItemName(String itemName) {
        this.itemName = itemName;
    }

    public String getProviderName() {
        return providerName;
    }

    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    public LocalDate getServiceDate() {
        return serviceDate;
    }

    public void setServiceDate(LocalDate serviceDate) {
        this.serviceDate = serviceDate;
    }

    public BigDecimal getClaimedAmount() {
        return claimedAmount;
    }

    public void setClaimedAmount(BigDecimal claimedAmount) {
        this.claimedAmount = claimedAmount;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public MedicalClaimDraftGenerationLine getSourceGenerationLine() {
        return sourceGenerationLine;
    }

    public String getExpenseIdentityKey() {
        return expenseIdentityKey;
    }

    /** Called only by MedicalClaimDraftGenerationService.apply() when materializing a generation line. */
    public void applyGenerationProvenance(MedicalClaimDraftGenerationLine sourceGenerationLine, String expenseIdentityKey) {
        this.sourceGenerationLine = sourceGenerationLine;
        this.expenseIdentityKey = expenseIdentityKey;
    }

    @Override
    public String auditEntityName() {
        return "MedicalClaimBillLine";
    }

    @Override
    public Long auditEntityId() {
        return id;
    }

    @Override
    public Map<String, Object> auditSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("claimId", claim != null ? claim.getId() : null);
        snapshot.put("category", category);
        snapshot.put("itemCode", itemCode);
        snapshot.put("itemName", itemName);
        snapshot.put("providerName", providerName);
        snapshot.put("serviceDate", serviceDate);
        snapshot.put("claimedAmount", claimedAmount);
        snapshot.put("quantity", quantity);
        snapshot.put("unit", unit);
        snapshot.put("remarks", remarks);
        snapshot.put("sourceGenerationLineId", sourceGenerationLine != null ? sourceGenerationLine.getId() : null);
        return snapshot;
    }
}
