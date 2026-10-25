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
 * V263: links one already-uploaded {@link EmployeeDocument} to an {@link EmployeeCeaClaim} as
 * evidence of a specific {@code documentType} (school/bonafide certificate, fee receipt, hostel
 * certificate, or other). Mirrors {@link TravelClaimDocument} exactly - a thin link row, never a
 * parallel document store; upload/storage/validation stays in the shared
 * {@code DocumentUploadService}/{@code DocumentStorageService} chain.
 */
@Entity
@Table(name = "employee_cea_claim_documents")
public class EmployeeCeaClaimDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claim_id", nullable = false)
    private EmployeeCeaClaim claim;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_document_id", nullable = false)
    private EmployeeDocument employeeDocument;

    /** SCHOOL_CERTIFICATE, FEE_RECEIPT, HOSTEL_CERTIFICATE, or OTHER. */
    @Column(name = "document_type", nullable = false, length = 40)
    private String documentType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by_employee_id", nullable = false)
    private Employee uploadedBy;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt = Instant.now();

    protected EmployeeCeaClaimDocument() {
    }

    public EmployeeCeaClaimDocument(EmployeeCeaClaim claim, EmployeeDocument employeeDocument, String documentType, Employee uploadedBy) {
        this.claim = claim;
        this.employeeDocument = employeeDocument;
        this.documentType = documentType;
        this.uploadedBy = uploadedBy;
    }

    public Long getId() { return id; }
    public EmployeeCeaClaim getClaim() { return claim; }
    public EmployeeDocument getEmployeeDocument() { return employeeDocument; }
    public String getDocumentType() { return documentType; }
    public Employee getUploadedBy() { return uploadedBy; }
    public Instant getUploadedAt() { return uploadedAt; }
}
