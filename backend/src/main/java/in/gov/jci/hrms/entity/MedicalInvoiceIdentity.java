package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * MED-9: one reserved canonical invoice identity, system-wide (every employee, every claim) - the
 * {@code uq_medical_invoice_identity_canonical_key} unique constraint IS the duplicate-invoice
 * guard. See {@link in.gov.jci.hrms.service.MedicalInvoiceIdentityService}.
 */
@Entity
@Table(name = "medical_invoice_identities")
public class MedicalInvoiceIdentity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "canonical_key", nullable = false, length = 500)
    private String canonicalKey;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_document_id", nullable = false, unique = true)
    private MedicalClaimDocument claimDocument;

    @Column(name = "issuer_provider_name", nullable = false, length = 200)
    private String issuerProviderName;

    @Column(name = "invoice_number", nullable = false, length = 100)
    private String invoiceNumber;

    @Column(name = "document_date", nullable = false)
    private LocalDate documentDate;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "reserved_at", nullable = false)
    private Instant reservedAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "release_reason", columnDefinition = "TEXT")
    private String releaseReason;

    protected MedicalInvoiceIdentity() {
    }

    public MedicalInvoiceIdentity(String canonicalKey, MedicalClaimDocument claimDocument, String issuerProviderName,
                                   String invoiceNumber, LocalDate documentDate, BigDecimal amount, Instant reservedAt) {
        this.canonicalKey = canonicalKey;
        this.claimDocument = claimDocument;
        this.issuerProviderName = issuerProviderName;
        this.invoiceNumber = invoiceNumber;
        this.documentDate = documentDate;
        this.amount = amount;
        this.reservedAt = reservedAt;
    }

    public Long getId() { return id; }
    public String getCanonicalKey() { return canonicalKey; }
    public MedicalClaimDocument getClaimDocument() { return claimDocument; }
    public String getIssuerProviderName() { return issuerProviderName; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public LocalDate getDocumentDate() { return documentDate; }
    public BigDecimal getAmount() { return amount; }
    public Instant getReservedAt() { return reservedAt; }
    public Instant getReleasedAt() { return releasedAt; }
    public String getReleaseReason() { return releaseReason; }

    public boolean isReleased() {
        return releasedAt != null;
    }

    public void release(String reason) {
        this.releasedAt = Instant.now();
        this.releaseReason = reason;
    }

    /** MED-9: one row per document, corrected in place (re-reserving if it had been released) - never a second row for the same document. */
    public void reReserve(String canonicalKey, String issuerProviderName, String invoiceNumber, LocalDate documentDate,
                           BigDecimal amount, Instant reservedAt) {
        this.canonicalKey = canonicalKey;
        this.issuerProviderName = issuerProviderName;
        this.invoiceNumber = invoiceNumber;
        this.documentDate = documentDate;
        this.amount = amount;
        this.reservedAt = reservedAt;
        this.releasedAt = null;
        this.releaseReason = null;
    }
}
