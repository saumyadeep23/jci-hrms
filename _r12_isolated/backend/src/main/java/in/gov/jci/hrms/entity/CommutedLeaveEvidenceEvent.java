package in.gov.jci.hrms.entity;
import jakarta.persistence.*; import java.time.Instant;
@Entity @Table(name="commuted_leave_evidence_events")
public class CommutedLeaveEvidenceEvent {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="leave_application_id") private LeaveApplication application;
 @Column(name="evidence_kind",nullable=false) private String evidenceKind;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="document_id") private EmployeeDocument document;
 @Column(nullable=false) private String action;
 @Enumerated(EnumType.STRING) @Column(name="verification_status",nullable=false) private DocumentVerificationStatus verificationStatus;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="actor_employee_id") private Employee actor;
 @Column(length=1000) private String remarks;
 @Column(name="created_at",insertable=false,updatable=false) private Instant createdAt;
 protected CommutedLeaveEvidenceEvent(){}
 public CommutedLeaveEvidenceEvent(LeaveApplication a,String kind,EmployeeDocument d,String action,DocumentVerificationStatus status,Employee actor,String remarks){this.application=a;this.evidenceKind=kind;this.document=d;this.action=action;this.verificationStatus=status;this.actor=actor;this.remarks=remarks;}
}
