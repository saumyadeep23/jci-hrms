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
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** PIMS_SPEC.md Step 8. */
@Entity
@Table(name = "employee_documents")
public class EmployeeDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_category", nullable = false, length = 50)
    private DocumentCategory documentCategory;

    @Column(name = "document_title", nullable = false, length = 200)
    private String documentTitle;

    @Column(name = "file_s3_key", nullable = false, length = 500)
    private String fileS3Key;

    @Column(name = "mime_type", nullable = false, length = 50)
    private String mimeType = "application/pdf";

    @Column(name = "file_size_bytes")
    private Long fileSizeBytes;

    @Column(name = "is_verified", nullable = false)
    private boolean verified = false;

    @Column(name = "verified_by", length = 150)
    private String verifiedBy;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @CreationTimestamp
    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    /* Phase 2C governance fields. Legacy rows intentionally have a null type. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "document_type_id")
    private DocumentType documentType;
    @Column(name = "original_filename", length = 255) private String originalFilename;
    @Column(name = "sha256", length = 64) private String sha256;
    @Enumerated(EnumType.STRING)
    @Column(name = "confidentiality", length = 30)
    private DocumentConfidentiality confidentiality = DocumentConfidentiality.RESTRICTED_HR;
    @Column(name = "document_date") private LocalDate documentDate;
    @Column(name = "effective_date") private LocalDate effectiveDate;
    @Column(name = "expiry_date") private LocalDate expiryDate;
    @Column(name = "retention_policy_version") private Long retentionPolicyVersion;
    @Column(name = "legal_hold", nullable = false) private boolean legalHold;
    @Enumerated(EnumType.STRING) @Column(name="verification_status", nullable=false) private DocumentVerificationStatus verificationStatus=DocumentVerificationStatus.PENDING;
    @Column(name="verification_remarks") private String verificationRemarks;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="verification_actor_employee_id") private Employee verificationActor;
    @Column(name="verification_decided_at") private Instant verificationDecidedAt;
    @Column(name="logical_document_id") private UUID logicalDocumentId;
    @Column(name="version_number") private Integer versionNumber;
    @Column(name="superseded_at") private Instant supersededAt;
    @Column(name="current_version",nullable=false) private boolean currentVersion;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="uploaded_by_employee_id", updatable=false) private Employee uploadedBy;
    @Version private Long version;

    protected EmployeeDocument() {
    }

    public EmployeeDocument(Employee employee, DocumentCategory documentCategory, String documentTitle, String fileS3Key) {
        this.employee = employee;
        this.documentCategory = documentCategory;
        this.documentTitle = documentTitle;
        this.fileS3Key = fileS3Key;
    }

    public Long getId() {
        return id;
    }

    public Employee getEmployee() {
        return employee;
    }

    public DocumentCategory getDocumentCategory() {
        return documentCategory;
    }

    public String getDocumentTitle() {
        return documentTitle;
    }

    public String getFileS3Key() {
        return fileS3Key;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }
    public void setFileSizeBytes(Long value) { this.fileSizeBytes = value; }
    public Long getFileSizeBytes() { return fileSizeBytes; }
    public Instant getUploadedAt() { return uploadedAt; }

    public void govern(DocumentType type, String filename, String digest, DocumentConfidentiality level,
                       LocalDate date, LocalDate effective, LocalDate expiry) {
        documentType = type; originalFilename = filename; sha256 = digest; confidentiality = level;
        documentDate = date; effectiveDate = effective; expiryDate = expiry;
        retentionPolicyVersion = type.getRetentionPolicy() == null ? null : type.getRetentionPolicy().getVersion();
    }

    public boolean isVerified() {
        return verified;
    }

    public String getVerifiedBy() {
        return verifiedBy;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }
    public DocumentType getDocumentType() { return documentType; }
    public String getOriginalFilename() { return originalFilename; }
    public String getSha256() { return sha256; }
    public DocumentConfidentiality getConfidentiality() { return confidentiality; }
    public LocalDate getDocumentDate() { return documentDate; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public Long getRetentionPolicyVersion() { return retentionPolicyVersion; }
    public boolean isLegalHold() { return legalHold; }
    public Long getVersion(){return version;}
    public DocumentVerificationStatus getVerificationStatus(){return verificationStatus;}
    public Integer getVersionNumber(){return versionNumber;}
    public boolean isCurrentVersion(){return currentVersion;}
    public UUID getLogicalDocumentId() { return logicalDocumentId; }
    public Instant getSupersededAt() { return supersededAt; }
    public Employee getUploadedBy() { return uploadedBy; }
    public Employee getVerificationActor() { return verificationActor; }
    public Instant getVerificationDecidedAt() { return verificationDecidedAt; }
    public String getVerificationRemarks() { return verificationRemarks; }

    /** Server-side attribution of who uploaded this version (actor); the subject stays {@link #getEmployee()}. */
    public void recordUploader(Employee actor) { this.uploadedBy = actor; }

    /** Establishes a server-owned logical chain; callers never supply these values. */
    public void beginLogicalDocument(UUID chainId, int number, boolean current) {
        if (chainId == null || number < 1) throw new IllegalArgumentException("Invalid document version identity");
        logicalDocumentId = chainId; versionNumber = number; currentVersion = current;
    }

    public void decideVerification(DocumentVerificationStatus status, Employee actor, String remarks, Instant decidedAt) {
        if (verificationStatus != DocumentVerificationStatus.PENDING) throw new IllegalStateException("Document verification is already decided");
        if (status != DocumentVerificationStatus.VERIFIED && status != DocumentVerificationStatus.REJECTED) throw new IllegalArgumentException("Invalid verification decision");
        if (status == DocumentVerificationStatus.REJECTED && (remarks == null || remarks.isBlank())) throw new IllegalArgumentException("Rejection reason is required");
        verificationStatus=status; verified=status==DocumentVerificationStatus.VERIFIED; verificationActor=actor;
        verifiedBy=actor.getEmployeeCode(); verifiedAt=decidedAt; verificationDecidedAt=decidedAt; verificationRemarks=remarks;
        if(status==DocumentVerificationStatus.VERIFIED) currentVersion=true;
    }

    /** A superseded version remains immutable historical evidence; only a VERIFIED current version can be superseded. */
    public void supersede(Instant at) {
        if (!currentVersion || verificationStatus != DocumentVerificationStatus.VERIFIED) throw new IllegalStateException("Only the current verified version can be superseded");
        currentVersion=false; supersededAt=at;
    }

    public boolean isSuperseded() { return supersededAt != null; }

    public DocumentLifecycleState lifecycleState() {
        return switch (verificationStatus) {
            case PENDING -> versionNumber != null && versionNumber > 1 ? DocumentLifecycleState.PENDING_REPLACEMENT : DocumentLifecycleState.PENDING_INITIAL;
            case REJECTED -> DocumentLifecycleState.REJECTED;
            case VERIFIED -> currentVersion ? DocumentLifecycleState.CURRENT_VERIFIED : supersededAt != null ? DocumentLifecycleState.SUPERSEDED : DocumentLifecycleState.VERIFIED;
        };
    }
}
