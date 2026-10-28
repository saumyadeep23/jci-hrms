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

import java.time.Instant;
import java.util.UUID;

/**
 * MED-12A: one document-to-draft generation attempt for a {@link MedicalClaim}. Immutable once
 * terminal ({@code COMPLETED}/{@code UNAVAILABLE}/{@code FAILED}) - only {@code status},
 * {@code completedAt}, {@code warningCodes} and {@code failureReason} are ever written after
 * creation, and only by {@code MedicalClaimDraftGenerationService} moving the run from
 * {@code PENDING} to a terminal state. {@code pendingDeadlineAt} bounds phase 2 (the actual
 * extraction call, held outside any DB lock - see the service's three-phase design) and backs the
 * abandoned-run recovery sweep for a crash between phase 1 and phase 3.
 */
@Entity
@Table(name = "medical_claim_draft_generations")
public class MedicalClaimDraftGeneration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private MedicalClaim claim;

    @Column(name = "run_uuid", nullable = false)
    private UUID runUuid;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MedicalClaimDraftGenerationStatus status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requested_by_employee_id", nullable = false)
    private Employee requestedBy;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "pending_deadline_at", nullable = false)
    private Instant pendingDeadlineAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "provider_code", nullable = false, length = 60)
    private String providerCode;

    @Column(name = "provider_version", length = 60)
    private String providerVersion;

    @Column(name = "schema_version", nullable = false)
    private int schemaVersion;

    @Column(name = "input_fingerprint", nullable = false, length = 64)
    private String inputFingerprint;

    @Column(name = "input_manifest", nullable = false, columnDefinition = "TEXT")
    private String inputManifest;

    @Column(name = "document_count", nullable = false)
    private int documentCount;

    @Column(name = "warning_codes", columnDefinition = "TEXT")
    private String warningCodes;

    @Column(name = "failure_reason", length = 100)
    private String failureReason;

    protected MedicalClaimDraftGeneration() {
    }

    public MedicalClaimDraftGeneration(MedicalClaim claim, UUID runUuid, Employee requestedBy, Instant requestedAt,
                                        Instant pendingDeadlineAt, String providerCode, String providerVersion,
                                        int schemaVersion, String inputFingerprint, String inputManifest,
                                        int documentCount) {
        this.claim = claim;
        this.runUuid = runUuid;
        this.status = MedicalClaimDraftGenerationStatus.PENDING;
        this.requestedBy = requestedBy;
        this.requestedAt = requestedAt;
        this.pendingDeadlineAt = pendingDeadlineAt;
        this.providerCode = providerCode;
        this.providerVersion = providerVersion;
        this.schemaVersion = schemaVersion;
        this.inputFingerprint = inputFingerprint;
        this.inputManifest = inputManifest;
        this.documentCount = documentCount;
    }

    public void complete(MedicalClaimDraftGenerationStatus terminalStatus, Instant completedAt, String warningCodes) {
        this.status = terminalStatus;
        this.completedAt = completedAt;
        this.warningCodes = warningCodes;
    }

    public void fail(Instant completedAt, String failureReason) {
        this.status = MedicalClaimDraftGenerationStatus.FAILED;
        this.completedAt = completedAt;
        this.failureReason = failureReason;
    }

    public Long getId() { return id; }
    public MedicalClaim getClaim() { return claim; }
    public UUID getRunUuid() { return runUuid; }
    public MedicalClaimDraftGenerationStatus getStatus() { return status; }
    public Employee getRequestedBy() { return requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getPendingDeadlineAt() { return pendingDeadlineAt; }
    public Instant getCompletedAt() { return completedAt; }
    public String getProviderCode() { return providerCode; }
    public String getProviderVersion() { return providerVersion; }
    public int getSchemaVersion() { return schemaVersion; }
    public String getInputFingerprint() { return inputFingerprint; }
    public String getInputManifest() { return inputManifest; }
    public int getDocumentCount() { return documentCount; }
    public String getWarningCodes() { return warningCodes; }
    public String getFailureReason() { return failureReason; }
}
