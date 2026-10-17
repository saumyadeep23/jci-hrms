package in.gov.jci.hrms.entity;

import in.gov.jci.hrms.audit.Auditable;
import in.gov.jci.hrms.audit.AuditableEntityListener;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Entity
@Table(name = "permanent_address_change_requests")
@EntityListeners(AuditableEntityListener.class)
public class PermanentAddressChangeRequest implements Auditable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "request_number", nullable = false, unique = true, length = 30) private String requestNumber;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Column(name = "current_snapshot", nullable = false, columnDefinition = "TEXT") private String currentSnapshot;
    @Column(name = "requested_payload", nullable = false, columnDefinition = "TEXT") private String requestedPayload;
    @Column(nullable = false, columnDefinition = "TEXT") private String reason;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "evidence_document_id", nullable = false) private EmployeeDocument evidenceDocument;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PersonnelChangeRequestStatus status = PersonnelChangeRequestStatus.PENDING;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "raised_by", nullable = false) private Employee raisedBy;
    @Column(name = "raised_at", nullable = false) private Instant raisedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "reviewed_by") private Employee reviewedBy;
    @Column(name = "reviewed_at") private Instant reviewedAt;
    @Column(name = "review_remarks", columnDefinition = "TEXT") private String reviewRemarks;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version @Column(nullable = false) private Long version;
    protected PermanentAddressChangeRequest() {}
    public PermanentAddressChangeRequest(String number, Employee employee, String current, String proposed, String reason, EmployeeDocument evidence) { this.requestNumber=number; this.employee=employee; this.currentSnapshot=current; this.requestedPayload=proposed; this.reason=reason; this.evidenceDocument=evidence; this.raisedBy=employee; this.raisedAt=Instant.now(); }
    public Long getId(){return id;} public String getRequestNumber(){return requestNumber;} public Employee getEmployee(){return employee;} public String getCurrentSnapshot(){return currentSnapshot;} public String getRequestedPayload(){return requestedPayload;} public String getReason(){return reason;} public EmployeeDocument getEvidenceDocument(){return evidenceDocument;} public PersonnelChangeRequestStatus getStatus(){return status;} public void setStatus(PersonnelChangeRequestStatus x){status=x;} public Employee getRaisedBy(){return raisedBy;} public Instant getRaisedAt(){return raisedAt;} public Employee getReviewedBy(){return reviewedBy;} public void setReviewedBy(Employee x){reviewedBy=x;} public Instant getReviewedAt(){return reviewedAt;} public void setReviewedAt(Instant x){reviewedAt=x;} public String getReviewRemarks(){return reviewRemarks;} public void setReviewRemarks(String x){reviewRemarks=x;} public Long getVersion(){return version;}
    @Override public String auditEntityName(){return "PermanentAddressChangeRequest";} @Override public Long auditEntityId(){return id;}
    @Override public Map<String,Object> auditSnapshot(){ Map<String,Object> s=new LinkedHashMap<>(); s.put("requestNumber",requestNumber); s.put("employeeId",employee==null?null:employee.getId()); s.put("evidenceDocumentId",evidenceDocument==null?null:evidenceDocument.getId()); s.put("status",status); return s; }
}
