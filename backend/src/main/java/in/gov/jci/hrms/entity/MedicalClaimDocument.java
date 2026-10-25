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
import java.time.Instant;
import java.time.LocalDate;

/**
 * MED-2: links an already-uploaded {@link EmployeeDocument} to a {@link MedicalClaim} as a typed,
 * optionally page-ranged piece of evidence (mirrors {@code TravelClaimDocument}'s "link row only,
 * reuse EmployeeDocument/DocumentUploadService for storage" shape exactly).
 *
 * <p>Two independent column groups, by design, so an employee edit never overwrites what the
 * system actually extracted (MEDICAL_WORKFLOW_REQUIREMENTS.md point 1: "Preserve this original
 * system draft and extraction provenance"):
 * <ul>
 *   <li>{@code extracted*} - exactly what {@link in.gov.jci.hrms.service.MedicalDocumentExtractionProvider}
 *       returned (or null/UNAVAILABLE, since no vendor is wired - see that interface's Javadoc).
 *       Never written to after {@link #recordExtraction}; immutable extraction provenance.</li>
 *   <li>{@code providerName}/{@code documentDate}/{@code invoiceNumber}/{@code amount} - the
 *       employee-editable "current" values, seeded from the extraction (if any) but freely
 *       corrected via {@link #identify}. These are what claim lines (MED-3) will reference.</li>
 * </ul>
 */
@Entity
@Table(name = "medical_claim_documents")
public class MedicalClaimDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_document_id", nullable = false)
    private EmployeeDocument employeeDocument;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 30)
    private MedicalClaimDocumentType documentType;

    @Column(name = "page_start")
    private Integer pageStart;

    @Column(name = "page_end")
    private Integer pageEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "identification_status", nullable = false, length = 25)
    private MedicalDocumentIdentificationStatus identificationStatus = MedicalDocumentIdentificationStatus.PENDING_IDENTIFICATION;

    @Column(name = "provider_name", length = 200)
    private String providerName;

    @Column(name = "document_date")
    private LocalDate documentDate;

    @Column(name = "invoice_number", length = 100)
    private String invoiceNumber;

    @Column(name = "amount", precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 20)
    private MedicalDocumentExtractionStatus extractionStatus = MedicalDocumentExtractionStatus.NOT_ATTEMPTED;

    @Column(name = "extraction_provider_code", length = 40)
    private String extractionProviderCode;

    @Column(name = "extraction_reason_code", length = 60)
    private String extractionReasonCode;

    @Column(name = "extracted_provider_name", length = 200)
    private String extractedProviderName;

    @Column(name = "extracted_document_date")
    private LocalDate extractedDocumentDate;

    @Column(name = "extracted_invoice_number", length = 100)
    private String extractedInvoiceNumber;

    @Column(name = "extracted_amount", precision = 12, scale = 2)
    private BigDecimal extractedAmount;

    @Column(name = "extraction_confidence", precision = 4, scale = 3)
    private BigDecimal extractionConfidence;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by_employee_id", nullable = false)
    private Employee uploadedBy;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt = Instant.now();

    protected MedicalClaimDocument() {
    }

    public MedicalClaimDocument(MedicalClaim claim, EmployeeDocument employeeDocument,
                                 MedicalClaimDocumentType documentType, Employee uploadedBy) {
        this.claim = claim;
        this.employeeDocument = employeeDocument;
        this.documentType = documentType;
        this.uploadedBy = uploadedBy;
    }

    public Long getId() { return id; }
    public MedicalClaim getClaim() { return claim; }
    public EmployeeDocument getEmployeeDocument() { return employeeDocument; }
    public MedicalClaimDocumentType getDocumentType() { return documentType; }
    public void setDocumentType(MedicalClaimDocumentType documentType) { this.documentType = documentType; }
    public Integer getPageStart() { return pageStart; }
    public void setPageStart(Integer pageStart) { this.pageStart = pageStart; }
    public Integer getPageEnd() { return pageEnd; }
    public void setPageEnd(Integer pageEnd) { this.pageEnd = pageEnd; }
    public MedicalDocumentIdentificationStatus getIdentificationStatus() { return identificationStatus; }
    public String getProviderName() { return providerName; }
    public LocalDate getDocumentDate() { return documentDate; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public BigDecimal getAmount() { return amount; }
    public MedicalDocumentExtractionStatus getExtractionStatus() { return extractionStatus; }
    public String getExtractionProviderCode() { return extractionProviderCode; }
    public String getExtractionReasonCode() { return extractionReasonCode; }
    public String getExtractedProviderName() { return extractedProviderName; }
    public LocalDate getExtractedDocumentDate() { return extractedDocumentDate; }
    public String getExtractedInvoiceNumber() { return extractedInvoiceNumber; }
    public BigDecimal getExtractedAmount() { return extractedAmount; }
    public BigDecimal getExtractionConfidence() { return extractionConfidence; }
    public Employee getUploadedBy() { return uploadedBy; }
    public Instant getUploadedAt() { return uploadedAt; }

    /**
     * Records the (possibly unavailable) extraction outcome exactly once. Never called again for
     * the same document - a re-extraction attempt is a new document in this version of the model.
     */
    public void recordExtraction(MedicalDocumentExtractionStatus status, String providerCode, String reasonCode,
                                  String providerName, LocalDate documentDate, String invoiceNumber,
                                  BigDecimal amount, BigDecimal confidence) {
        this.extractionStatus = status;
        this.extractionProviderCode = providerCode;
        this.extractionReasonCode = reasonCode;
        this.extractedProviderName = providerName;
        this.extractedDocumentDate = documentDate;
        this.extractedInvoiceNumber = invoiceNumber;
        this.extractedAmount = amount;
        this.extractionConfidence = confidence;
    }

    /** Employee identification/correction - never touches the extracted* columns above. */
    public void identify(MedicalClaimDocumentType documentType, Integer pageStart, Integer pageEnd,
                          String providerName, LocalDate documentDate, String invoiceNumber, BigDecimal amount) {
        this.documentType = documentType;
        this.pageStart = pageStart;
        this.pageEnd = pageEnd;
        this.providerName = providerName;
        this.documentDate = documentDate;
        this.invoiceNumber = invoiceNumber;
        this.amount = amount;
        this.identificationStatus = MedicalDocumentIdentificationStatus.IDENTIFIED;
    }
}
