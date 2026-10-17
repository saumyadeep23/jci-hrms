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

import java.time.Instant;
import java.time.LocalDate;

/** Evidence / document reference attached to a reconciliation change request. */
@Entity
@Table(name = "post_reconciliation_evidences")
public class PostReconciliationEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private PostReconciliationRequest request;

    /** SOURCE_DOC | CLEARANCE_ORDER | EVIDENCE */
    @Column(name = "ref_type", nullable = false, length = 30)
    private String refType;

    @Column(name = "ref_text", nullable = false, columnDefinition = "TEXT")
    private String refText;

    @Column(name = "ref_date")
    private LocalDate refDate;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "uploaded_by", length = 100)
    private String uploadedBy;

    @CreationTimestamp
    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    protected PostReconciliationEvidence() {
    }

    public PostReconciliationEvidence(PostReconciliationRequest request, String refType,
                                       String refText, LocalDate refDate, String notes,
                                       String uploadedBy) {
        this.request = request;
        this.refType = refType;
        this.refText = refText;
        this.refDate = refDate;
        this.notes = notes;
        this.uploadedBy = uploadedBy;
    }

    public Long getId() { return id; }
    public PostReconciliationRequest getRequest() { return request; }
    public String getRefType() { return refType; }
    public String getRefText() { return refText; }
    public LocalDate getRefDate() { return refDate; }
    public String getNotes() { return notes; }
    public String getUploadedBy() { return uploadedBy; }
    public Instant getUploadedAt() { return uploadedAt; }
}
