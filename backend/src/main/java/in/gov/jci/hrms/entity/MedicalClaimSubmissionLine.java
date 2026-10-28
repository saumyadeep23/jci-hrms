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

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * MED-3: frozen copy of one {@link MedicalClaimBillLine} at the moment of its {@link MedicalClaimSubmission}.
 * {@code sourceBillLine} is traceability only (nulled if the live line is later removed after a
 * return-and-resubmit edit) - this row, not the live line, is what the printable claim and any
 * downstream scrutiny render.
 */
@Entity
@Table(name = "medical_claim_submission_lines")
public class MedicalClaimSubmissionLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id", nullable = false)
    private MedicalClaimSubmission submission;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_bill_line_id")
    private MedicalClaimBillLine sourceBillLine;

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

    /** MED-12A: per-line provenance frozen at submit time - which generation line (if any)
     * produced this submitted line, copied from the live bill line's own provenance. This, not a
     * single claim/submission-level field, is authoritative: live lines can originate from
     * several generation runs plus manual additions. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_generation_line_id")
    private MedicalClaimDraftGenerationLine sourceGenerationLine;

    protected MedicalClaimSubmissionLine() {
    }

    public MedicalClaimSubmissionLine(MedicalClaimSubmission submission, MedicalClaimBillLine sourceBillLine) {
        this.submission = submission;
        this.sourceBillLine = sourceBillLine;
        this.category = sourceBillLine.getCategory();
        this.itemCode = sourceBillLine.getItemCode();
        this.itemName = sourceBillLine.getItemName();
        this.providerName = sourceBillLine.getProviderName();
        this.serviceDate = sourceBillLine.getServiceDate();
        this.claimedAmount = sourceBillLine.getClaimedAmount();
        this.quantity = sourceBillLine.getQuantity();
        this.unit = sourceBillLine.getUnit();
        this.remarks = sourceBillLine.getRemarks();
        this.sourceGenerationLine = sourceBillLine.getSourceGenerationLine();
    }

    public Long getId() {
        return id;
    }

    public MedicalClaimSubmission getSubmission() {
        return submission;
    }

    public MedicalClaimBillLine getSourceBillLine() {
        return sourceBillLine;
    }

    public MedicalRateCategory getCategory() {
        return category;
    }

    public String getItemCode() {
        return itemCode;
    }

    public String getItemName() {
        return itemName;
    }

    public String getProviderName() {
        return providerName;
    }

    public LocalDate getServiceDate() {
        return serviceDate;
    }

    public BigDecimal getClaimedAmount() {
        return claimedAmount;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public String getUnit() {
        return unit;
    }

    public String getRemarks() {
        return remarks;
    }

    public MedicalClaimDraftGenerationLine getSourceGenerationLine() {
        return sourceGenerationLine;
    }
}
