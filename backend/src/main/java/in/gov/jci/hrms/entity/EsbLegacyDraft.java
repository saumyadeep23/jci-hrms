package in.gov.jci.hrms.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Entity @Table(name="esb_legacy_draft")
public class EsbLegacyDraft {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="esb_master_id", nullable=false) private EsbMaster esbMaster;
 @Column(name="part_number", nullable=false, length=4) private String partNumber;
 @Column(name="event_category", nullable=false, length=80) private String eventCategory;
 @Column(name="event_rank", nullable=false) private Integer eventRank;
 @Column(name="effective_date", nullable=false) private LocalDate effectiveDate;
 @Column(name="order_date") private LocalDate orderDate;
 @Column(name="order_reference", length=150) private String orderReference;
 @JdbcTypeCode(SqlTypes.JSON) @Column(name="event_data", nullable=false, columnDefinition="jsonb") private Map<String,Object> eventData=new LinkedHashMap<>();
 @Column(name="evidentiary_status", length=40) private String evidentiaryStatus;
 @Enumerated(EnumType.STRING) @Column(name="workflow_status", nullable=false, length=20) private EsbLegacyWorkflowStatus workflowStatus=EsbLegacyWorkflowStatus.DRAFT;
 @Column(name="rejection_reason") private String rejectionReason;
 @Column(name="created_by", nullable=false, length=150) private String createdBy;
 @Column(name="reviewer_id", length=150) private String reviewerId;
 @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="created_at_ist", nullable=false, updatable=false) private Instant createdAtIst=Instant.now();
 @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="updated_at_ist", nullable=false) private Instant updatedAtIst=Instant.now();
 protected EsbLegacyDraft() { }
 public EsbLegacyDraft(EsbMaster master,String part,String category,Integer rank,LocalDate effective,LocalDate orderDate,String orderReference,Map<String,Object> data,String evidentiary,String createdBy){this.esbMaster=master;partNumber=part;eventCategory=category;eventRank=rank;effectiveDate=effective;this.orderDate=orderDate;this.orderReference=orderReference;if(data!=null)eventData.putAll(data);evidentiaryStatus=evidentiary;this.createdBy=createdBy;}
 public Long getId(){return id;} public EsbMaster getEsbMaster(){return esbMaster;} public String getPartNumber(){return partNumber;} public String getEventCategory(){return eventCategory;} public Integer getEventRank(){return eventRank;} public LocalDate getEffectiveDate(){return effectiveDate;} public LocalDate getOrderDate(){return orderDate;} public String getOrderReference(){return orderReference;} public Map<String,Object> getEventData(){return eventData;} public String getEvidentiaryStatus(){return evidentiaryStatus;} public EsbLegacyWorkflowStatus getWorkflowStatus(){return workflowStatus;} public String getCreatedBy(){return createdBy;} public String getReviewerId(){return reviewerId;} public String getRejectionReason(){return rejectionReason;}
 public void submit(String submitter){ if(!createdBy.equals(submitter)) throw new IllegalStateException("Only the draft creator may submit it"); if(workflowStatus!=EsbLegacyWorkflowStatus.DRAFT&&workflowStatus!=EsbLegacyWorkflowStatus.RETURNED)throw new IllegalStateException("Only DRAFT or RETURNED entries may be submitted"); workflowStatus=EsbLegacyWorkflowStatus.SUBMITTED; rejectionReason=null; touch(); }
 public void approve(String reviewer){requireSubmitted(); workflowStatus=EsbLegacyWorkflowStatus.APPROVED;reviewerId=reviewer;touch();} public void returnForCorrection(String reviewer,String reason){requireSubmitted();workflowStatus=EsbLegacyWorkflowStatus.RETURNED;reviewerId=reviewer;rejectionReason=reason;touch();}
 private void requireSubmitted(){if(workflowStatus!=EsbLegacyWorkflowStatus.SUBMITTED)throw new IllegalStateException("Only SUBMITTED drafts can be reviewed");} private void touch(){updatedAtIst=Instant.now();}
}
