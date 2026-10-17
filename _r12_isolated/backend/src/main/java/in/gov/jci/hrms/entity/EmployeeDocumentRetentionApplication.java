package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.time.LocalDate;

/** Historical retention calculation evidence. This entity deliberately has no destructive cascades. */
@Entity @Table(name = "employee_document_retention_applications")
public class EmployeeDocumentRetentionApplication {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "document_id", nullable = false) private EmployeeDocument document;
 @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "policy_revision_id", nullable = false) private RetentionPolicyRevision policyRevision;
 @Column(name = "basis_date") private LocalDate basisDate; @Column(name = "retention_due_date") private LocalDate retentionDueDate;
 @Enumerated(EnumType.STRING) @Column(name = "eligibility_status", nullable = false) private RetentionApplicationStatus eligibilityStatus;
 @CreationTimestamp @Column(name = "calculated_at", nullable = false, updatable = false) private Instant calculatedAt;
 protected EmployeeDocumentRetentionApplication() {}
 public EmployeeDocumentRetentionApplication(EmployeeDocument document, RetentionPolicyRevision revision, LocalDate basisDate, LocalDate due, RetentionApplicationStatus status) {this.document=document;policyRevision=revision;this.basisDate=basisDate;retentionDueDate=due;eligibilityStatus=status;}
 public Long getId(){return id;} public EmployeeDocument getDocument(){return document;} public RetentionPolicyRevision getPolicyRevision(){return policyRevision;} public LocalDate getBasisDate(){return basisDate;} public LocalDate getRetentionDueDate(){return retentionDueDate;} public RetentionApplicationStatus getEligibilityStatus(){return eligibilityStatus;}
}
