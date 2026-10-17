package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;

/** V138 hold record; released and expired records remain evidence. */
@Entity @Table(name = "employee_document_holds")
public class EmployeeDocumentHold {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @Enumerated(EnumType.STRING) @Column(name="target_kind",nullable=false) private DocumentHoldTargetKind targetKind;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="target_document_id") private EmployeeDocument targetDocument;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="target_employee_id") private Employee targetEmployee;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="target_document_type_id") private DocumentType targetDocumentType;
 @Column(name="case_reference",length=150) private String caseReference; @Column(nullable=false,length=100) private String basis; @Column(nullable=false,columnDefinition="TEXT") private String reason; @Column(length=150) private String authority; @Column(length=150) private String owner;
 @Enumerated(EnumType.STRING) @Column(nullable=false) private DocumentHoldStatus status;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="placed_by_employee_id",nullable=false) private Employee placedBy;
 @CreationTimestamp @Column(name="placed_at",nullable=false,updatable=false) private Instant placedAt; @Column(name="review_at") private Instant reviewAt; @Column(name="expires_at") private Instant expiresAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="released_by_employee_id") private Employee releasedBy; @Column(name="released_at") private Instant releasedAt; @Column(name="release_reason",columnDefinition="TEXT") private String releaseReason;
 @Version private Long version; @CreationTimestamp @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt; @UpdateTimestamp @Column(name="updated_at",nullable=false) private Instant updatedAt;
 protected EmployeeDocumentHold() {}
 public static EmployeeDocumentHold forDocument(EmployeeDocument document, Employee actor, String basis, String reason, Instant expiresAt) { return create(DocumentHoldTargetKind.DOCUMENT, document, null, null, actor, basis, reason, expiresAt); }
 public static EmployeeDocumentHold forEmployee(Employee employee, Employee actor, String basis, String reason, Instant expiresAt) { return create(DocumentHoldTargetKind.EMPLOYEE, null, employee, null, actor, basis, reason, expiresAt); }
 public static EmployeeDocumentHold forDocumentType(DocumentType type, Employee actor, String basis, String reason, Instant expiresAt) { return create(DocumentHoldTargetKind.DOCUMENT_TYPE, null, null, type, actor, basis, reason, expiresAt); }
 private static EmployeeDocumentHold create(DocumentHoldTargetKind kind, EmployeeDocument document, Employee employee, DocumentType type, Employee actor, String basis, String reason, Instant expiresAt) { if (basis==null||basis.isBlank()||reason==null||reason.isBlank()||expiresAt==null) throw new IllegalArgumentException("Hold basis, reason and expiry are required"); EmployeeDocumentHold h=new EmployeeDocumentHold(); h.targetKind=kind;h.targetDocument=document;h.targetEmployee=employee;h.targetDocumentType=type;h.placedBy=actor;h.basis=basis;h.reason=reason;h.expiresAt=expiresAt;h.status=DocumentHoldStatus.ACTIVE;return h; }
 public void release(Employee actor, String reason, Instant at) { if(status!=DocumentHoldStatus.ACTIVE) throw new IllegalStateException("Only an active hold can be released"); if(reason==null||reason.isBlank()) throw new IllegalArgumentException("Release reason is required"); status=DocumentHoldStatus.RELEASED;releasedBy=actor;releaseReason=reason;releasedAt=at; }
 public void expire(Instant at) { if(status==DocumentHoldStatus.ACTIVE && !expiresAt.isAfter(at)) status=DocumentHoldStatus.EXPIRED; }
 public Long getId(){return id;} public DocumentHoldTargetKind getTargetKind(){return targetKind;} public DocumentHoldStatus getStatus(){return status;} public Instant getExpiresAt(){return expiresAt;} public EmployeeDocument getTargetDocument(){return targetDocument;} public Employee getTargetEmployee(){return targetEmployee;} public DocumentType getTargetDocumentType(){return targetDocumentType;} public Long getVersion(){return version;}
}
