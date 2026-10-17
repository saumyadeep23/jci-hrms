package in.gov.jci.hrms.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="esb_reconciliation_queue") public class EsbReconciliationQueue {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="esb_master_id",nullable=false) private EsbMaster esbMaster;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="event_id",nullable=false) private EsbEventLedger event;
 @Column(name="issue_type",nullable=false,length=40) private String issueType; @Column(nullable=false) private String description; @Column(nullable=false,length=20) private String status="PENDING";
 @Column(name="resolved_by",length=150) private String resolvedBy; @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss",timezone="Asia/Kolkata") @Column(name="resolved_at_ist") private Instant resolvedAtIst; @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss",timezone="Asia/Kolkata") @Column(name="created_at_ist",nullable=false,updatable=false) private Instant createdAtIst=Instant.now();
 protected EsbReconciliationQueue(){} public EsbReconciliationQueue(EsbMaster master,EsbEventLedger event,String type,String description){esbMaster=master;this.event=event;issueType=type;this.description=description;} public Long getId(){return id;} public EsbMaster getEsbMaster(){return esbMaster;} public EsbEventLedger getEvent(){return event;} public String getIssueType(){return issueType;} public String getStatus(){return status;} public String getDescription(){return description;} public String getResolvedBy(){return resolvedBy;} public Instant getResolvedAtIst(){return resolvedAtIst;} public Instant getCreatedAtIst(){return createdAtIst;} public void resolve(String actor){status="RESOLVED";resolvedBy=actor;resolvedAtIst=Instant.now();}
}
