package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Retrospective pay ("arrear") revision against an already approved leave encashment (in-service EL or terminal EL/HPL).
 * A purely FINANCIAL record: it holds the frozen leave days for the calculation but never references or posts a leave
 * ledger row. Identity (source_type, source_id, arrear_type, revision_ref) is unique in the database.
 */
@Entity @Table(name="leave_financial_revisions")
public class LeaveFinancialRevision {
 public static final String IN_SERVICE_EL="IN_SERVICE_EL_ENCASHMENT", TERMINAL="TERMINAL_LEAVE_ENCASHMENT";
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="source_type",nullable=false,updatable=false) private String sourceType;
 @Column(name="source_id",nullable=false,updatable=false) private Long sourceId;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="employee_id",updatable=false) private Employee employee;
 @Column(name="arrear_type",nullable=false,updatable=false) private String arrearType;
 @Column(name="revision_ref",nullable=false,updatable=false) private String revisionRef;
 @Column(name="revision_effective_date",nullable=false,updatable=false) private LocalDate revisionEffectiveDate;
 @Column(name="original_effective_date",nullable=false,updatable=false) private LocalDate originalEffectiveDate;
 @Column(name="frozen_el_days",nullable=false,updatable=false) private BigDecimal frozenElDays;
 @Column(name="frozen_hpl_days",nullable=false,updatable=false) private BigDecimal frozenHplDays;
 @Column(name="original_basic",nullable=false,updatable=false) private BigDecimal originalBasic;
 @Column(name="original_da_rate",nullable=false,updatable=false) private BigDecimal originalDaRate;
 @Column(name="revised_basic",nullable=false,updatable=false) private BigDecimal revisedBasic;
 @Column(name="revised_da_rate",nullable=false,updatable=false) private BigDecimal revisedDaRate;
 @Column(name="original_entitlement",nullable=false,updatable=false) private BigDecimal originalEntitlement;
 @Column(name="prior_arrears",nullable=false,updatable=false) private BigDecimal priorArrears;
 @Column(name="revised_cumulative_entitlement",nullable=false,updatable=false) private BigDecimal revisedCumulativeEntitlement;
 @Column(name="arrear_amount",nullable=false,updatable=false) private BigDecimal arrearAmount;
 @Column(name="formula_version",nullable=false,updatable=false) private String formulaVersion;
 @Enumerated(EnumType.STRING) @Column(nullable=false) private LeaveFinancialRevisionStatus status=LeaveFinancialRevisionStatus.CALCULATED;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="calculated_by",updatable=false) private Employee calculatedBy;
 @Column(name="calculated_at",insertable=false,updatable=false) private Instant calculatedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="verified_by") private Employee verifiedBy;
 @Column(name="verified_at") private Instant verifiedAt;
 @Column(name="payee_details_verified",nullable=false) private boolean payeeDetailsVerified;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="approved_by") private Employee approvedBy;
 @Column(name="approved_at") private Instant approvedAt;
 @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="financial_event_id") private LeaveFinancialEvent financialEvent;
 @Column(name="service_book_entry_id") private Long serviceBookEntryId;
 @Column(name="disbursed_at") private Instant disbursedAt;
 @Column(length=1000) private String remarks;
 protected LeaveFinancialRevision(){}
 public LeaveFinancialRevision(String sourceType,Long sourceId,Employee payee,String arrearType,String revisionRef,LocalDate revisionEffective,LocalDate originalEffective,
   BigDecimal el,BigDecimal hpl,BigDecimal origBasic,BigDecimal origDa,BigDecimal revBasic,BigDecimal revDa,BigDecimal origEntitlement,BigDecimal prior,BigDecimal cumulative,
   BigDecimal arrear,String formulaVersion,Employee maker,String remarks){
  this.sourceType=sourceType;this.sourceId=sourceId;this.employee=payee;this.arrearType=arrearType;this.revisionRef=revisionRef;this.revisionEffectiveDate=revisionEffective;this.originalEffectiveDate=originalEffective;
  this.frozenElDays=el;this.frozenHplDays=hpl;this.originalBasic=origBasic;this.originalDaRate=origDa;this.revisedBasic=revBasic;this.revisedDaRate=revDa;this.originalEntitlement=origEntitlement;
  this.priorArrears=prior;this.revisedCumulativeEntitlement=cumulative;this.arrearAmount=arrear;this.formulaVersion=formulaVersion;this.calculatedBy=maker;this.remarks=remarks;}
 public Long getId(){return id;} public String getSourceType(){return sourceType;} public Long getSourceId(){return sourceId;} public Employee getEmployee(){return employee;}
 public String getArrearType(){return arrearType;} public String getRevisionRef(){return revisionRef;} public LocalDate getRevisionEffectiveDate(){return revisionEffectiveDate;}
 public LocalDate getOriginalEffectiveDate(){return originalEffectiveDate;} public BigDecimal getFrozenElDays(){return frozenElDays;} public BigDecimal getFrozenHplDays(){return frozenHplDays;}
 public BigDecimal getOriginalEntitlement(){return originalEntitlement;} public BigDecimal getPriorArrears(){return priorArrears;} public BigDecimal getRevisedCumulativeEntitlement(){return revisedCumulativeEntitlement;}
 public BigDecimal getArrearAmount(){return arrearAmount;} public LeaveFinancialRevisionStatus getStatus(){return status;} public Employee getCalculatedBy(){return calculatedBy;}
 public Employee getVerifiedBy(){return verifiedBy;} public Employee getApprovedBy(){return approvedBy;} public LeaveFinancialEvent getFinancialEvent(){return financialEvent;}
 public Long getServiceBookEntryId(){return serviceBookEntryId;} public boolean isPayeeDetailsVerified(){return payeeDetailsVerified;}
 public BigDecimal getRevisedBasic(){return revisedBasic;} public BigDecimal getRevisedDaRate(){return revisedDaRate;} public BigDecimal getOriginalBasic(){return originalBasic;} public BigDecimal getOriginalDaRate(){return originalDaRate;}
 public void verify(Employee v,boolean payeeVerified){verifiedBy=v;verifiedAt=Instant.now();payeeDetailsVerified=payeeVerified;status=LeaveFinancialRevisionStatus.VERIFIED;}
 public void approve(Employee a,LeaveFinancialEvent event){approvedBy=a;approvedAt=Instant.now();financialEvent=event;status=LeaveFinancialRevisionStatus.DISBURSEMENT_PENDING;}
 public void reject(String reason){status=LeaveFinancialRevisionStatus.REJECTED;remarks=reason;}
 public void disbursed(Long serviceBookId){disbursedAt=Instant.now();serviceBookEntryId=serviceBookId;status=LeaveFinancialRevisionStatus.DISBURSED;}
}
