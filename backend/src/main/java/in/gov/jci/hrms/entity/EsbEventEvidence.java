package in.gov.jci.hrms.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="esb_event_evidence")
public class EsbEventEvidence {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="esb_event_ledger_id", nullable=false) private EsbEventLedger eventLedger;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="document_id", nullable=false) private EmployeeDocument document;
 @Column(name="evidence_type", nullable=false, length=60) private String evidenceType;
 @Column(name="created_by", nullable=false, length=150) private String createdBy;
 @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt=Instant.now();
 protected EsbEventEvidence(){} public Long getId(){return id;} public EsbEventLedger getEventLedger(){return eventLedger;} public EmployeeDocument getDocument(){return document;}
 public String getEvidenceType(){return evidenceType;}
 public EsbEventEvidence(EsbEventLedger eventLedger, EmployeeDocument document, String evidenceType, String createdBy){this.eventLedger=eventLedger;this.document=document;this.evidenceType=evidenceType;this.createdBy=createdBy;}
}
