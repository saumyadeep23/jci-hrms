package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.util.UUID;

/** Durable V138 side-effect evidence. It is persisted before any storage operation. */
@Entity @Table(name="employee_document_purge_attempts")
public class EmployeeDocumentPurgeAttempt {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="disposition_id",nullable=false) private EmployeeDocumentDisposition disposition;
 @Column(name="operation_id",nullable=false,unique=true) private UUID operationId; @Column(name="attempt_number",nullable=false) private Integer attemptNumber;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="executor_employee_id") private Employee executor;
 @Enumerated(EnumType.STRING) @Column(name="storage_outcome",nullable=false) private DocumentPurgeStorageOutcome storageOutcome;
 @Column(name="safe_error_code",length=80) private String safeErrorCode; @CreationTimestamp @Column(name="executed_at",nullable=false,updatable=false) private Instant executedAt; @Column(name="evidence_hash",length=64) private String evidenceHash;
 protected EmployeeDocumentPurgeAttempt() {}
 public EmployeeDocumentPurgeAttempt(EmployeeDocumentDisposition disposition, UUID operationId, Integer number, Employee executor, DocumentPurgeStorageOutcome outcome){this.disposition=disposition;this.operationId=operationId;this.attemptNumber=number;this.executor=executor;this.storageOutcome=outcome;}
 public Long getId(){return id;} public EmployeeDocumentDisposition getDisposition(){return disposition;} public UUID getOperationId(){return operationId;} public DocumentPurgeStorageOutcome getStorageOutcome(){return storageOutcome;} public Integer getAttemptNumber(){return attemptNumber;}
 public void recordOutcome(DocumentPurgeStorageOutcome outcome,String safeCode){storageOutcome=outcome;safeErrorCode=safeCode;}
}
