package in.gov.jci.hrms.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Entity @Table(name = "esb_event_ledger")
public class EsbEventLedger {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name="esb_master_id", nullable=false) private EsbMaster esbMaster;
    @Column(name="part_number", nullable=false, length=4) private String partNumber;
    @Column(name="event_type", nullable=false, length=80) private String eventType;
    @Column(name="effective_date", nullable=false) private LocalDate effectiveDate;
    @Column(name="event_rank", nullable=false) private Integer eventRank;
    @Column(name="order_date") private LocalDate orderDate;
    @Column(name="order_reference", length=150) private String orderReference;
    @Column(name="event_description") private String eventDescription;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="event_snapshot", nullable=false, columnDefinition="jsonb") private Map<String,Object> eventSnapshot = new LinkedHashMap<>();
    @Column(name="source_module", length=80) private String sourceModule;
    @Column(name="source_transaction_id", length=150) private String sourceTransactionId;
    @Column(name="ingestion_type", nullable=false, length=20) private String ingestionType;
    @Column(name="evidentiary_status", length=40) private String evidentiaryStatus;
    @Column(name="workflow_status", nullable=false, length=40) private String workflowStatus = "APPROVED";
    @Column(name="evidence_completeness", length=40) private String evidenceCompleteness;
    @Column(name="event_status", nullable=false, length=40) private String eventStatus = "ACTIVE";
    @Column(name="evidence_completeness_status", nullable=false, length=50) private String evidenceCompletenessStatus = "COMPLETE";
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="parent_event_id") private EsbEventLedger parentEvent;
    @Column(name="created_by", nullable=false, length=150) private String createdBy;
    @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="created_at", nullable=false, updatable=false) private Instant createdAt = Instant.now();
    protected EsbEventLedger() { }
    public EsbEventLedger(EsbMaster esbMaster, String partNumber, String eventType, LocalDate effectiveDate, Integer eventRank, String ingestionType, String createdBy) { this.esbMaster=esbMaster; this.partNumber=partNumber; this.eventType=eventType; this.effectiveDate=effectiveDate; this.eventRank=eventRank; this.ingestionType=ingestionType; this.createdBy=createdBy; }
    public Long getId(){return id;} public EsbMaster getEsbMaster(){return esbMaster;} public String getPartNumber(){return partNumber;} public String getEventType(){return eventType;} public LocalDate getEffectiveDate(){return effectiveDate;} public Integer getEventRank(){return eventRank;} public LocalDate getOrderDate(){return orderDate;} public String getOrderReference(){return orderReference;} public Map<String,Object> getEventSnapshot(){return eventSnapshot;} public String getEvidentiaryStatus(){return evidentiaryStatus;} public String getWorkflowStatus(){return workflowStatus;} public Instant getCreatedAt(){return createdAt;}
    public void setOrderDate(LocalDate orderDate){this.orderDate=orderDate;} public void setOrderReference(String orderReference){this.orderReference=orderReference;} public void setEventSnapshot(Map<String,Object> eventSnapshot){this.eventSnapshot=eventSnapshot==null?new LinkedHashMap<>():new LinkedHashMap<>(eventSnapshot);}
    public void setSourceModule(String sourceModule){this.sourceModule=sourceModule;} public String getSourceModule(){return sourceModule;}
    public void setSourceTransactionId(String sourceTransactionId){this.sourceTransactionId=sourceTransactionId;}
    public void setEvidentiaryStatus(String evidentiaryStatus){this.evidentiaryStatus=evidentiaryStatus;}
    public String getEventStatus(){return eventStatus;} public void setEventStatus(String eventStatus){this.eventStatus=eventStatus;} public String getEvidenceCompletenessStatus(){return evidenceCompletenessStatus;} public void setEvidenceCompletenessStatus(String value){evidenceCompletenessStatus=value;} public EsbEventLedger getParentEvent(){return parentEvent;} public void setParentEvent(EsbEventLedger parent){parentEvent=parent;}
}
