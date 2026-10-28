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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * MED-12A: one immutable candidate expense line proposed by a {@link MedicalClaimDraftGeneration}
 * run - never updated after insert. {@code expenseIdentityKey} is a POSITIONAL identity
 * ({@code sourceDocumentId + lineOrdinal}, never provider+item+amount+date), so a routine
 * amount correction on re-extraction of the same document/position is still recognized as "the
 * same line" while two different documents' legitimately repeated identical purchases stay
 * distinct. Many rows across different runs share the same key by design - see
 * {@code MedicalClaimDraftGenerationService.apply} for how that is used.
 */
@Entity
@Table(name = "medical_claim_draft_generation_lines")
public class MedicalClaimDraftGenerationLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "generation_id", nullable = false)
    private MedicalClaimDraftGeneration generation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_result_id", nullable = false)
    private MedicalClaimDraftGenerationDocumentResult documentResult;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_document_id")
    private MedicalClaimDocument sourceDocument;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_document_type", length = 30)
    private MedicalClaimDocumentType sourceDocumentType;

    @Column(name = "source_page_start")
    private Integer sourcePageStart;

    @Column(name = "source_page_end")
    private Integer sourcePageEnd;

    @Column(name = "line_ordinal", nullable = false)
    private int lineOrdinal;

    @Column(name = "expense_identity_key", nullable = false, length = 80)
    private String expenseIdentityKey;

    /** Deterministic document-type mapping where unambiguous; null when the employee must pick explicitly. */
    @Enumerated(EnumType.STRING)
    @Column(name = "category_hint", length = 20)
    private MedicalRateCategory categoryHint;

    @Column(name = "item_name", nullable = false, length = 200)
    private String itemName;

    @Column(name = "quantity", precision = 10, scale = 2)
    private BigDecimal quantity;

    @Column(name = "unit", length = 30)
    private String unit;

    @Column(name = "unit_amount", precision = 12, scale = 2)
    private BigDecimal unitAmount;

    @Column(name = "discount_amount", precision = 12, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "tax_amount", precision = 12, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "net_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal netAmount;

    @Column(name = "confidence", precision = 4, scale = 3)
    private BigDecimal confidence;

    @Column(name = "warning_codes", columnDefinition = "TEXT")
    private String warningCodes;

    @Column(name = "possible_deposit", nullable = false)
    private boolean possibleDeposit;

    @Column(name = "requires_review", nullable = false)
    private boolean requiresReview;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MedicalClaimDraftGenerationLine() {
    }

    public MedicalClaimDraftGenerationLine(MedicalClaimDraftGeneration generation,
            MedicalClaimDraftGenerationDocumentResult documentResult, MedicalClaimDocument sourceDocument,
            MedicalClaimDocumentType sourceDocumentType, Integer sourcePageStart, Integer sourcePageEnd,
            int lineOrdinal, String expenseIdentityKey, MedicalRateCategory categoryHint, String itemName,
            BigDecimal quantity, String unit, BigDecimal unitAmount, BigDecimal discountAmount,
            BigDecimal taxAmount, BigDecimal netAmount, BigDecimal confidence, String warningCodes,
            boolean possibleDeposit, boolean requiresReview) {
        this.generation = generation;
        this.documentResult = documentResult;
        this.sourceDocument = sourceDocument;
        this.sourceDocumentType = sourceDocumentType;
        this.sourcePageStart = sourcePageStart;
        this.sourcePageEnd = sourcePageEnd;
        this.lineOrdinal = lineOrdinal;
        this.expenseIdentityKey = expenseIdentityKey;
        this.categoryHint = categoryHint;
        this.itemName = itemName;
        this.quantity = quantity;
        this.unit = unit;
        this.unitAmount = unitAmount;
        this.discountAmount = discountAmount;
        this.taxAmount = taxAmount;
        this.netAmount = netAmount;
        this.confidence = confidence;
        this.warningCodes = warningCodes;
        this.possibleDeposit = possibleDeposit;
        this.requiresReview = requiresReview;
    }

    public Long getId() { return id; }
    public MedicalClaimDraftGeneration getGeneration() { return generation; }
    public MedicalClaimDraftGenerationDocumentResult getDocumentResult() { return documentResult; }
    public MedicalClaimDocument getSourceDocument() { return sourceDocument; }
    public MedicalClaimDocumentType getSourceDocumentType() { return sourceDocumentType; }
    public Integer getSourcePageStart() { return sourcePageStart; }
    public Integer getSourcePageEnd() { return sourcePageEnd; }
    public int getLineOrdinal() { return lineOrdinal; }
    public String getExpenseIdentityKey() { return expenseIdentityKey; }
    public MedicalRateCategory getCategoryHint() { return categoryHint; }
    public String getItemName() { return itemName; }
    public BigDecimal getQuantity() { return quantity; }
    public String getUnit() { return unit; }
    public BigDecimal getUnitAmount() { return unitAmount; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getNetAmount() { return netAmount; }
    public BigDecimal getConfidence() { return confidence; }
    public String getWarningCodes() { return warningCodes; }
    public boolean isPossibleDeposit() { return possibleDeposit; }
    public boolean isRequiresReview() { return requiresReview; }
    public Instant getCreatedAt() { return createdAt; }
}
