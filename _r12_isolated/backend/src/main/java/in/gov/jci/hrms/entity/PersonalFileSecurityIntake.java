package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** Durable, metadata-only V137 record of one e-Personal File security-admission attempt. */
@Entity
@Table(name = "personal_file_security_intakes")
public class PersonalFileSecurityIntake {
    @Id @Column(name = "correlation_id", nullable = false) private UUID correlationId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "actor_employee_id") private Employee actor;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "subject_employee_id") private Employee subject;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "source_document_id") private EmployeeDocument sourceDocument;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "document_type_id") private DocumentType documentType;
    @Column(nullable = false, length = 20) private String source;
    @Column(nullable = false, length = 32) private String state;
    @Column(name = "reason_code", length = 80) private String reasonCode;
    @Column(name = "scan_provider", length = 80) private String scanProvider;
    @Column(name = "scan_engine_version", length = 80) private String scanEngineVersion;
    @Column(name = "redaction_policy_version", length = 40) private String redactionPolicyVersion;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "admitted_document_id") private EmployeeDocument admittedDocument;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected PersonalFileSecurityIntake() { }

    public PersonalFileSecurityIntake(UUID correlationId, Employee actor, Employee subject, EmployeeDocument sourceDocument,
            DocumentType documentType, String source, String state, String reasonCode, String scanProvider,
            String scanEngineVersion, String redactionPolicyVersion, Instant completedAt) {
        this.correlationId = correlationId; this.actor = actor; this.subject = subject; this.sourceDocument = sourceDocument;
        this.documentType = documentType; this.source = source; this.state = state; this.reasonCode = reasonCode;
        this.scanProvider = scanProvider; this.scanEngineVersion = scanEngineVersion;
        this.redactionPolicyVersion = redactionPolicyVersion; this.completedAt = completedAt;
    }

    public void linkAdmittedDocument(EmployeeDocument document) { this.admittedDocument = document; }
}
