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

import java.time.Instant;

/**
 * MED-3: immutable rendered printable JCI-format claim (PDF) and its download audit - mirrors
 * {@link TravelClaimBillArtifact} exactly, including the plain-{@code byte[]}/BYTEA mapping note
 * (no {@code @Lob}: it maps to a large-object OID under the PostgreSQL dialect, which fails schema
 * validation against a BYTEA column).
 */
@Entity
@Table(name = "medical_claim_submission_artifacts")
public class MedicalClaimSubmissionArtifact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id", nullable = false)
    private MedicalClaimSubmission submission;

    @Column(name = "content_hash", nullable = false)
    private String contentHash;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "downloaded_by_employee_id", nullable = false)
    private Employee downloadedByEmployee;

    @Column(name = "downloaded_by_username", nullable = false)
    private String downloadedByUsername;

    @Column(name = "downloaded_at", nullable = false)
    private Instant downloadedAt;

    @Column(name = "pdf_content", nullable = false)
    private byte[] pdfContent;

    protected MedicalClaimSubmissionArtifact() {
    }

    public MedicalClaimSubmissionArtifact(MedicalClaimSubmission submission, String contentHash, Instant generatedAt,
                                           Employee downloadedByEmployee, String downloadedByUsername,
                                           Instant downloadedAt, byte[] pdfContent) {
        this.submission = submission;
        this.contentHash = contentHash;
        this.generatedAt = generatedAt;
        this.downloadedByEmployee = downloadedByEmployee;
        this.downloadedByUsername = downloadedByUsername;
        this.downloadedAt = downloadedAt;
        this.pdfContent = pdfContent;
    }

    public Long getId() {
        return id;
    }

    public MedicalClaimSubmission getSubmission() {
        return submission;
    }

    public String getContentHash() {
        return contentHash;
    }

    public byte[] getPdfContent() {
        return pdfContent;
    }
}
