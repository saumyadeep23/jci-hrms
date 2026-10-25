package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

/**
 * Governed historical-balance take-on for the statutory EL / HPL heads.
 * LEGACY -> RECONCILIATION_REQUIRED -> VERIFIED -> UNIFIED_ACTIVE; there is no shortcut and no typed balance.
 * UNKNOWN != ZERO: a NULL balance can never be certified or activated. The preparer (or importer) can never certify their own record.
 * Activation posts exactly one opening ledger entry (never INITIAL_JOINING_CREDIT) and is idempotent and row-locked.
 * CL / RH are calendar-year Leave Card entitlements credited by the accrual engine; they are not reconciled here.
 */
@Service
public class LeaveReconciliationService {
 static final Set<String> STATUTORY_HEADS=Set.of("EL","HPL");

 private final LeaveBalanceReconciliationRepository reconciliations;
 private final LeaveBalanceRepository balances;
 private final LeaveLedgerEntryRepository ledger;
 private final EmployeeRepository employees;
 private final LeaveReconciliationAuditRepository audit;

 public LeaveReconciliationService(LeaveBalanceReconciliationRepository r,LeaveBalanceRepository b,LeaveLedgerEntryRepository l,EmployeeRepository e,LeaveReconciliationAuditRepository a){
  reconciliations=r; balances=b; ledger=l; employees=e; audit=a;
 }

 /** The maker takes the record into reconciliation (LEGACY), or is recorded as its preparer when an inventory row has none. Idempotent once a preparer exists. */
 @Transactional
 public LeaveBalanceReconciliation prepare(Long reconciliationId,Long actorId){
  LeaveBalanceReconciliation r=lock(reconciliationId);
  requireStatutory(r);
  Employee actor=employee(actorId,"Preparer");
  LeaveReconciliationStatus before=r.getStatus();
  if(before==LeaveReconciliationStatus.LEGACY){
   r.setStatus(LeaveReconciliationStatus.RECONCILIATION_REQUIRED); r.setPreparedBy(actor); r.setPreparedAt(Instant.now());
   record(r,"PREPARED",before,actorId,null,null,null);
  }else if(before==LeaveReconciliationStatus.RECONCILIATION_REQUIRED){
   if(r.getPreparedBy()!=null) return r;
   r.setPreparedBy(actor); r.setPreparedAt(Instant.now());
   record(r,"PREPARER_RECORDED",before,actorId,null,null,null);
  }else throw new BusinessRuleViolationException("Only LEGACY or RECONCILIATION_REQUIRED records can be prepared (current: "+before+")");
  return reconciliations.saveAndFlush(r);
 }

 /** Checker certification: the value and take-on date are supplied explicitly by HR from the evidence; nothing is derived. */
 @Transactional
 public LeaveBalanceReconciliation certify(Long reconciliationId,BigDecimal certifiedValue,Long certifierId,LocalDate takeOnAsOfDate,String evidence){
  LeaveBalanceReconciliation r=lock(reconciliationId);
  requireStatutory(r);
  if(r.getStatus()!=LeaveReconciliationStatus.RECONCILIATION_REQUIRED)
   throw new BusinessRuleViolationException("Only RECONCILIATION_REQUIRED records can be certified (current: "+r.getStatus()+")");
  if(certifiedValue==null||certifiedValue.signum()<0)
   throw new BusinessRuleViolationException("Certified balance must be explicitly provided and non-negative (UNKNOWN is not ZERO)");
  if(evidence==null||evidence.isBlank()) throw new BusinessRuleViolationException("Evidence reference is mandatory");
  if(takeOnAsOfDate==null) throw new BusinessRuleViolationException("TAKE_ON_AS_OF_DATE is mandatory");
  if(takeOnAsOfDate.isAfter(LocalDate.now())) throw new BusinessRuleViolationException("TAKE_ON_AS_OF_DATE cannot be in the future");
  if(takeOnAsOfDate.getYear()!=r.getBalanceYear()) throw new BusinessRuleViolationException("TAKE_ON_AS_OF_DATE must fall in balance year "+r.getBalanceYear());
  Employee certifier=employee(certifierId,"Certifier");
  if(r.getPreparedBy()==null) throw new BusinessRuleViolationException("Maker not recorded: the record must be prepared before it can be certified");
  if(r.getPreparedBy().getId().equals(certifierId)||(r.getImportedBy()!=null&&r.getImportedBy().getId().equals(certifierId)))
   throw new BusinessRuleViolationException("Maker-checker violation: the preparer of a reconciliation cannot certify it");

  Instant now=Instant.now();
  r.setProposedOpeningBalance(certifiedValue); r.setEvidenceReference(evidence.trim()); r.setTakeOnAsOfDate(takeOnAsOfDate);
  r.setVerifiedAt(now); r.setVerifiedBy(certifier); r.setCertifiedAt(now);
  r.setStatus(LeaveReconciliationStatus.VERIFIED);
  record(r,"CERTIFIED",LeaveReconciliationStatus.RECONCILIATION_REQUIRED,certifierId,certifiedValue,takeOnAsOfDate,evidence.trim());
  return reconciliations.saveAndFlush(r);
 }

 /** The checker rejects a certification before activation; the record returns to reconciliation and can be corrected and certified again. Every step stays in the audit. */
 @Transactional
 public LeaveBalanceReconciliation returnForCorrection(Long reconciliationId,Long actorId,String reason){
  LeaveBalanceReconciliation r=lock(reconciliationId);
  if(r.getStatus()!=LeaveReconciliationStatus.VERIFIED)
   throw new BusinessRuleViolationException("Only VERIFIED records can be returned for correction (current: "+r.getStatus()+")");
  if(reason==null||reason.isBlank()) throw new BusinessRuleViolationException("A reason is mandatory when returning a reconciliation for correction");
  employee(actorId,"Actor");
  record(r,"RETURNED_FOR_CORRECTION",LeaveReconciliationStatus.VERIFIED,actorId,r.getProposedOpeningBalance(),r.getTakeOnAsOfDate(),reason.trim());
  r.setVerifiedAt(null); r.setVerifiedBy(null); r.setCertifiedAt(null);
  r.setStatus(LeaveReconciliationStatus.RECONCILIATION_REQUIRED);
  return reconciliations.saveAndFlush(r);
 }

 /**
  * Exactly-once take-on: one immutable opening ledger entry linked to the reconciliation.
  * A verified baseline take-on is itself the opening evidence, so it is adopted rather
  * than posted a second time as MIGRATION_OPENING_BALANCE.  This keeps the statutory
  * ledger and its running balance faithful to the certified opening amount.
  */
 @Transactional
 public LeaveBalanceReconciliation activate(Long reconciliationId,Long activatorId){
  LeaveBalanceReconciliation r=lock(reconciliationId);
  if(r.getStatus()==LeaveReconciliationStatus.UNIFIED_ACTIVE&&r.getOpeningLedgerEntry()!=null) return r;
  requireStatutory(r);
  if(r.getStatus()!=LeaveReconciliationStatus.VERIFIED)
   throw new BusinessRuleViolationException("Only VERIFIED reconciliations can be activated (current: "+r.getStatus()+")");
  if(r.getProposedOpeningBalance()==null) throw new BusinessRuleViolationException("Cannot activate: no certified opening balance");
  if(r.getTakeOnAsOfDate()==null) throw new BusinessRuleViolationException("Cannot activate: no TAKE_ON_AS_OF_DATE");
  Employee activator=employee(activatorId,"Activator");

  LeaveBalance b=balances.findForUpdate(r.getEmployee().getId(),r.getLeaveType().getId(),r.getBalanceYear())
   .orElseGet(()->balances.saveAndFlush(new LeaveBalance(r.getEmployee(),r.getLeaveType(),r.getBalanceYear(),BigDecimal.ZERO)));
  if(b.getAuthorityState()==LeaveAuthorityState.UNIFIED_ACTIVE)
   throw new BusinessRuleViolationException("Cannot activate: the balance is already UNIFIED_ACTIVE, a take-on would double-count");
  if(b.getUsedDays().signum()!=0||b.getReservedDays().signum()!=0||b.getBufferDays().signum()!=0||b.getReservedBufferDays().signum()!=0)
   throw new BusinessRuleViolationException("Cannot activate: the projection already carries usage, reservations or buffer; settle them before the take-on");

  BigDecimal certified=r.getProposedOpeningBalance();
  BigDecimal before=b.getPermanentBalance();
  LeaveLedgerEntry opening=ledger.findByEmployeeIdAndSourceAndEntryDateBetween(
    r.getEmployee().getId(), LeaveLedgerSource.BASELINE_TAKEON, r.getTakeOnAsOfDate(), r.getTakeOnAsOfDate()).stream()
   .filter(entry -> entry.getLeaveType().getId().equals(r.getLeaveType().getId()))
   .filter(entry -> entry.getDeltaDays().compareTo(certified)==0)
   .findFirst().orElse(null);
  if(opening==null){
   opening=new LeaveLedgerEntry(r.getEmployee(),r.getLeaveType(),r.getTakeOnAsOfDate(),certified.subtract(before),
    "Certified migration opening balance ("+r.getSourceType()+" "+r.getSourceReference()+")",LeaveLedgerSource.MIGRATION_OPENING_BALANCE);
   opening.setTransactionCategory("MIGRATION_OPENING_BALANCE");
   opening.setSanctionReference("LEAVE_RECONCILIATION#"+r.getId());
   opening.setPreBalance(before); opening.setPostBalance(certified); opening.setPreBuffer(BigDecimal.ZERO); opening.setPostBuffer(BigDecimal.ZERO);
   opening.setActorEmployee(activator); opening.setApproverEmployee(r.getVerifiedBy());
   opening=ledger.saveAndFlush(opening);
  }

  b.setCreditedDays(certified); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
  balances.saveAndFlush(b);

  r.setOpeningLedgerEntry(opening); r.setActivatedAt(Instant.now()); r.setActivatedBy(activator);
  r.setStatus(LeaveReconciliationStatus.UNIFIED_ACTIVE);
  record(r,"ACTIVATED",LeaveReconciliationStatus.VERIFIED,activatorId,certified,r.getTakeOnAsOfDate(),"opening ledger entry "+opening.getId());
  return reconciliations.saveAndFlush(r);
 }

 private LeaveBalanceReconciliation lock(Long id){
  return reconciliations.findForUpdate(id).orElseThrow(()->new BusinessRuleViolationException("Reconciliation record not found"));
 }

 private Employee employee(Long id,String role){
  if(id==null) throw new BusinessRuleViolationException(role+" identity is required");
  return employees.findById(id).orElseThrow(()->new BusinessRuleViolationException(role+" employee not found"));
 }

 private void requireStatutory(LeaveBalanceReconciliation r){
  if(!STATUTORY_HEADS.contains(r.getLeaveType().getCode()))
   throw new BusinessRuleViolationException("Only EL and HPL are reconciled; "+r.getLeaveType().getCode()+" is a calendar-year Leave Card entitlement credited by the accrual engine");
 }

 private void record(LeaveBalanceReconciliation r,String action,LeaveReconciliationStatus before,Long actorId,BigDecimal value,LocalDate takeOn,String reason){
  LeaveReconciliationStatus after=switch(action){
   case "PREPARED","PREPARER_RECORDED","RETURNED_FOR_CORRECTION"->LeaveReconciliationStatus.RECONCILIATION_REQUIRED;
   case "CERTIFIED"->LeaveReconciliationStatus.VERIFIED;
   default->LeaveReconciliationStatus.UNIFIED_ACTIVE;
  };
  audit.save(new LeaveReconciliationAuditEvent(r.getId(),action,before,after,actorId,value,takeOn,reason));
 }
}
