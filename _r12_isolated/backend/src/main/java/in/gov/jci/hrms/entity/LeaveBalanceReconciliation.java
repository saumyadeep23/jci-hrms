package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Governed historical-balance take-on record. A NULL balance is UNKNOWN, never zero. Lifecycle: LEGACY, RECONCILIATION_REQUIRED, VERIFIED, UNIFIED_ACTIVE. */
@Entity @Table(name="leave_balance_reconciliations", uniqueConstraints=@UniqueConstraint(columnNames={"employee_id","leave_type_id","balance_year"}))
public class LeaveBalanceReconciliation {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="employee_id") private Employee employee;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="leave_type_id") private LeaveType leaveType;
 @Column(name="balance_year",nullable=false) private Integer balanceYear;
 @Column(name="legacy_ordinary_available",precision=8,scale=4) private BigDecimal legacyOrdinaryAvailable;
 @Column(name="legacy_overall_current",precision=8,scale=4) private BigDecimal legacyOverallCurrent;
 @Column(name="legacy_encashable_current",precision=8,scale=4) private BigDecimal legacyEncashableCurrent;
 @Column(name="legacy_enjoyable_current",precision=8,scale=4) private BigDecimal legacyEnjoyableCurrent;
 @Column(name="ledger_derived_balance",precision=8,scale=4) private BigDecimal ledgerDerivedBalance;
 @Column(name="proposed_opening_balance",precision=8,scale=4) private BigDecimal proposedOpeningBalance;
 @Enumerated(EnumType.STRING) @Column(nullable=false) private LeaveReconciliationStatus status;
 @Column(name="reason_code") private String reasonCode;
 @Column(name="evidence_reference") private String evidenceReference;
 @Column(name="prepared_at",nullable=false) private Instant preparedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="prepared_by_employee_id") private Employee preparedBy;
 @Column(name="verified_at") private Instant verifiedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="verified_by_employee_id") private Employee verifiedBy;
 @OneToOne(fetch=FetchType.LAZY) @JoinColumn(name="opening_ledger_entry_id") private LeaveLedgerEntry openingLedgerEntry;
 @Column(name="source_type") private String sourceType;
 @Column(name="source_reference") private String sourceReference;
 @Column(name="source_period") private String sourcePeriod;
 @Column(name="take_on_as_of_date") private LocalDate takeOnAsOfDate;
 @Column(name="source_document_ref") private String sourceDocumentRef;
 @Column(name="imported_at") private Instant importedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="imported_by_employee_id") private Employee importedBy;
 @Column(name="certified_at") private Instant certifiedAt;
 @Column(name="activated_at") private Instant activatedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="activated_by_employee_id") private Employee activatedBy;
 protected LeaveBalanceReconciliation() {}
 public LeaveBalanceReconciliation(Employee emp,LeaveType lt,Integer yr){
  this.employee=emp; this.leaveType=lt; this.balanceYear=yr;
  this.status=LeaveReconciliationStatus.LEGACY; this.preparedAt=Instant.now();
 }
 public Long getId(){return id;} public Employee getEmployee(){return employee;} public LeaveType getLeaveType(){return leaveType;}
 public Integer getBalanceYear(){return balanceYear;}
 public LeaveReconciliationStatus getStatus(){return status;} public void setStatus(LeaveReconciliationStatus v){status=v;}
 public BigDecimal getLegacyOrdinaryAvailable(){return legacyOrdinaryAvailable;} public BigDecimal getLedgerDerivedBalance(){return ledgerDerivedBalance;}
 public BigDecimal getProposedOpeningBalance(){return proposedOpeningBalance;} public void setProposedOpeningBalance(BigDecimal v){proposedOpeningBalance=v;}
 public String getReasonCode(){return reasonCode;}
 public String getEvidenceReference(){return evidenceReference;} public void setEvidenceReference(String v){evidenceReference=v;}
 public Instant getPreparedAt(){return preparedAt;} public void setPreparedAt(Instant v){preparedAt=v;}
 public Employee getPreparedBy(){return preparedBy;} public void setPreparedBy(Employee v){preparedBy=v;}
 public Instant getVerifiedAt(){return verifiedAt;} public void setVerifiedAt(Instant v){verifiedAt=v;}
 public Employee getVerifiedBy(){return verifiedBy;} public void setVerifiedBy(Employee v){verifiedBy=v;}
 public LeaveLedgerEntry getOpeningLedgerEntry(){return openingLedgerEntry;} public void setOpeningLedgerEntry(LeaveLedgerEntry v){openingLedgerEntry=v;}
 public String getSourceType(){return sourceType;} public void setSourceType(String v){sourceType=v;}
 public String getSourceReference(){return sourceReference;} public void setSourceReference(String v){sourceReference=v;}
 public String getSourcePeriod(){return sourcePeriod;} public void setSourcePeriod(String v){sourcePeriod=v;}
 public LocalDate getTakeOnAsOfDate(){return takeOnAsOfDate;} public void setTakeOnAsOfDate(LocalDate v){takeOnAsOfDate=v;}
 public String getSourceDocumentRef(){return sourceDocumentRef;} public void setSourceDocumentRef(String v){sourceDocumentRef=v;}
 public Instant getImportedAt(){return importedAt;} public void setImportedAt(Instant v){importedAt=v;}
 public Employee getImportedBy(){return importedBy;} public void setImportedBy(Employee v){importedBy=v;}
 public Instant getCertifiedAt(){return certifiedAt;} public void setCertifiedAt(Instant v){certifiedAt=v;}
 public Instant getActivatedAt(){return activatedAt;} public void setActivatedAt(Instant v){activatedAt=v;}
 public Employee getActivatedBy(){return activatedBy;} public void setActivatedBy(Employee v){activatedBy=v;}
 public void setEmployee(Employee v){employee=v;} public void setLeaveType(LeaveType v){leaveType=v;} public void setBalanceYear(Integer v){balanceYear=v;}
}
