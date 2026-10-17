package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;

/** V138 maker-checker disposition record. All transitions are service-controlled. */
@Entity @Table(name="employee_document_dispositions")
public class EmployeeDocumentDisposition {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="document_id",nullable=false) private EmployeeDocument document;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="retention_application_id",nullable=false) private EmployeeDocumentRetentionApplication retentionApplication;
 @Enumerated(EnumType.STRING) @Column(nullable=false) private DocumentDispositionStatus status;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="requested_by_employee_id",nullable=false) private Employee requestedBy;
 @CreationTimestamp @Column(name="requested_at",nullable=false,updatable=false) private Instant requestedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="approved_by_employee_id") private Employee approvedBy;
 @Column(name="approved_at") private Instant approvedAt; @Column(name="rejection_reason",columnDefinition="TEXT") private String rejectionReason; @Version private Long version;
 protected EmployeeDocumentDisposition() {}
 public EmployeeDocumentDisposition(EmployeeDocument document, EmployeeDocumentRetentionApplication application, Employee requestedBy, DocumentDispositionStatus status){this.document=document;this.retentionApplication=application;this.requestedBy=requestedBy;this.status=status;}
 public Long getId(){return id;} public EmployeeDocument getDocument(){return document;} public EmployeeDocumentRetentionApplication getRetentionApplication(){return retentionApplication;} public DocumentDispositionStatus getStatus(){return status;} public Employee getRequestedBy(){return requestedBy;} public Employee getApprovedBy(){return approvedBy;} public Long getVersion(){return version;}
 public void approve(Employee checker, Instant at) { if(status!=DocumentDispositionStatus.PENDING_APPROVAL) throw new IllegalStateException("Disposition is not pending approval"); if(checker.getId().equals(requestedBy.getId())) throw new IllegalArgumentException("Maker cannot approve their own disposition"); status=DocumentDispositionStatus.APPROVED;approvedBy=checker;approvedAt=at; }
 public void reject(Employee checker, String reason) { if(status!=DocumentDispositionStatus.PENDING_APPROVAL) throw new IllegalStateException("Disposition is not pending approval"); if(checker.getId().equals(requestedBy.getId())) throw new IllegalArgumentException("Maker cannot reject their own disposition"); if(reason==null||reason.isBlank()) throw new IllegalArgumentException("Rejection reason is required"); status=DocumentDispositionStatus.REJECTED;approvedBy=checker;rejectionReason=reason; }
 public void blockByHold(){ if(status==DocumentDispositionStatus.PENDING_APPROVAL||status==DocumentDispositionStatus.APPROVED) status=DocumentDispositionStatus.BLOCKED_BY_HOLD; }
 public void beginExecution(){if(status!=DocumentDispositionStatus.APPROVED&&status!=DocumentDispositionStatus.EXECUTION_FAILED_RETRYABLE)throw new IllegalStateException("Disposition is not executable");status=DocumentDispositionStatus.EXECUTING;}
 public void completeExecution(){if(status!=DocumentDispositionStatus.EXECUTING)throw new IllegalStateException("Disposition is not executing");status=DocumentDispositionStatus.EXECUTED;}
 public void failExecution(boolean retryable){if(status!=DocumentDispositionStatus.EXECUTING)throw new IllegalStateException("Disposition is not executing");status=retryable?DocumentDispositionStatus.EXECUTION_FAILED_RETRYABLE:DocumentDispositionStatus.EXECUTION_FAILED_TERMINAL;}
}
