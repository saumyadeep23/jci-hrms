package in.gov.jci.hrms.entity;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="esb_legacy_draft_evidence")
public class EsbLegacyDraftEvidence {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="draft_id", nullable=false) private EsbLegacyDraft draft;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="document_id", nullable=false) private EmployeeDocument document;
 @Column(name="evidence_type",nullable=false,length=60) private String evidenceType;
 @Column(name="is_opening_leave_balance_sheet",nullable=false) private boolean openingLeaveBalanceSheet;
 @Column(name="attached_by",nullable=false,length=150) private String attachedBy;
 @JsonFormat(pattern="dd-MM-yyyy HH:mm:ss", timezone="Asia/Kolkata") @Column(name="attached_at_ist",nullable=false,updatable=false) private Instant attachedAtIst=Instant.now();
 protected EsbLegacyDraftEvidence(){} public EsbLegacyDraftEvidence(EsbLegacyDraft draft,EmployeeDocument document,String type,boolean opening,String by){this.draft=draft;this.document=document;evidenceType=type;openingLeaveBalanceSheet=opening;attachedBy=by;}
 public Long getId(){return id;} public EsbLegacyDraft getDraft(){return draft;} public EmployeeDocument getDocument(){return document;} public String getEvidenceType(){return evidenceType;} public boolean isOpeningLeaveBalanceSheet(){return openingLeaveBalanceSheet;}
}
