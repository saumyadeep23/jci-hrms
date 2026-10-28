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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * MED-12A: immutable, one row per document a {@link MedicalClaimDraftGeneration} run actually
 * processed - the complete per-document extraction snapshot (header fields, treatment context,
 * field-level confidence, exact model/config version used), not just the assembled expense lines
 * in {@link MedicalClaimDraftGenerationLine}. Never updated after insert.
 */
@Entity
@Table(name = "medical_claim_draft_generation_document_results")
public class MedicalClaimDraftGenerationDocumentResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "generation_id", nullable = false)
    private MedicalClaimDraftGeneration generation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claim_document_id")
    private MedicalClaimDocument claimDocument;

    @Column(name = "provider_code", length = 60)
    private String providerCode;

    @Column(name = "provider_version", length = 60)
    private String providerVersion;

    @Column(name = "schema_version")
    private Integer schemaVersion;

    @Column(name = "extracted_provider_name", length = 200)
    private String extractedProviderName;

    @Column(name = "extracted_document_date")
    private LocalDate extractedDocumentDate;

    @Column(name = "extracted_invoice_number", length = 100)
    private String extractedInvoiceNumber;

    @Column(name = "extracted_header_amount", precision = 12, scale = 2)
    private BigDecimal extractedHeaderAmount;

    @Column(name = "extracted_patient_name", length = 200)
    private String extractedPatientName;

    @Column(name = "extracted_treatment_info", columnDefinition = "TEXT")
    private String extractedTreatmentInfo;

    @Column(name = "document_warning_codes", columnDefinition = "TEXT")
    private String documentWarningCodes;

    /** One confidence value per header field, e.g. {"documentDate":0.92,"invoiceNumber":0.4}. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "header_field_confidence", columnDefinition = "JSONB")
    private String headerFieldConfidence;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MedicalClaimDraftGenerationDocumentResult() {
    }

    public MedicalClaimDraftGenerationDocumentResult(MedicalClaimDraftGeneration generation,
            MedicalClaimDocument claimDocument, String providerCode, String providerVersion, Integer schemaVersion,
            String extractedProviderName, LocalDate extractedDocumentDate, String extractedInvoiceNumber,
            BigDecimal extractedHeaderAmount, String extractedPatientName, String extractedTreatmentInfo,
            String documentWarningCodes, String headerFieldConfidence) {
        this.generation = generation;
        this.claimDocument = claimDocument;
        this.providerCode = providerCode;
        this.providerVersion = providerVersion;
        this.schemaVersion = schemaVersion;
        this.extractedProviderName = extractedProviderName;
        this.extractedDocumentDate = extractedDocumentDate;
        this.extractedInvoiceNumber = extractedInvoiceNumber;
        this.extractedHeaderAmount = extractedHeaderAmount;
        this.extractedPatientName = extractedPatientName;
        this.extractedTreatmentInfo = extractedTreatmentInfo;
        this.documentWarningCodes = documentWarningCodes;
        this.headerFieldConfidence = headerFieldConfidence;
    }

    public Long getId() { return id; }
    public MedicalClaimDraftGeneration getGeneration() { return generation; }
    public MedicalClaimDocument getClaimDocument() { return claimDocument; }
    public String getProviderCode() { return providerCode; }
    public String getProviderVersion() { return providerVersion; }
    public Integer getSchemaVersion() { return schemaVersion; }
    public String getExtractedProviderName() { return extractedProviderName; }
    public LocalDate getExtractedDocumentDate() { return extractedDocumentDate; }
    public String getExtractedInvoiceNumber() { return extractedInvoiceNumber; }
    public BigDecimal getExtractedHeaderAmount() { return extractedHeaderAmount; }
    public String getExtractedPatientName() { return extractedPatientName; }
    public String getExtractedTreatmentInfo() { return extractedTreatmentInfo; }
    public String getDocumentWarningCodes() { return documentWarningCodes; }
    public String getHeaderFieldConfidence() { return headerFieldConfidence; }
    public Instant getCreatedAt() { return createdAt; }
}
