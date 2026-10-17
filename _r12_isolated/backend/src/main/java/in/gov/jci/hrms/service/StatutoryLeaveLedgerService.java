package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Single posting boundary for every UNIFIED_ACTIVE EL/HPL projection mutation. */
@Service
public class StatutoryLeaveLedgerService {
 private static final BigDecimal ZERO=new BigDecimal("0.0000");
 private final LeaveBalanceRepository balances; private final LeaveLedgerEntryRepository ledger;
 public StatutoryLeaveLedgerService(LeaveBalanceRepository balances,LeaveLedgerEntryRepository ledger){this.balances=balances;this.ledger=ledger;}

 public boolean isActive(Long employeeId,Long leaveTypeId,int year){return balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId,leaveTypeId,year).map(b->b.getAuthorityState()==LeaveAuthorityState.UNIFIED_ACTIVE).orElse(false);}
// P3: a row exists but is not yet UNIFIED_ACTIVE-verified -> callers return a controlled reconciliation-required state instead of guessing.
 public boolean isReconciliationRequired(Long employeeId,Long leaveTypeId,int year){return balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId,leaveTypeId,year).map(b->b.getAuthorityState()==LeaveAuthorityState.RECONCILIATION_REQUIRED).orElse(false);}
 public LeaveBalance lock(Long employeeId,Long leaveTypeId,int year){return balances.findForUpdate(employeeId,leaveTypeId,year).orElseThrow(()->new BusinessRuleViolationException("No statutory leave projection provisioned"));}

 /** Unlocked read of the unified available balance - used by LeaveEncashmentService's 50% maximum-encashment cap check (an eligibility gate, not a balance mutation); reserveEncashment() below still re-locks and re-checks availability authoritatively at reservation time. */
 public BigDecimal unifiedAvailable(Long employeeId,Long leaveTypeId,int year){return balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId,leaveTypeId,year).map(LeaveBalance::getUnifiedAvailableDays).orElseThrow(()->new BusinessRuleViolationException("No statutory leave projection provisioned"));}

 @Transactional
 public void reserve(LeaveApplication app,LeaveType target,BigDecimal amount){
  LeaveBalance b=lock(app.getEmployee().getId(),target.getId(),app.getStartDate().getYear()); requireActive(b);
  if(b.getUnifiedAvailableDays().compareTo(amount)<0) throw new InsufficientLeaveBalanceException("Insufficient leave balance: available "+b.getUnifiedAvailableDays()+", requested "+amount);
  BigDecimal fromBuffer="EL".equals(target.getCode())?amount.min(b.getAvailableBufferDays()):ZERO;
  BigDecimal fromPermanent=amount.subtract(fromBuffer);
  b.setReservedBufferDays(b.getReservedBufferDays().add(fromBuffer)); b.setReservedDays(b.getReservedDays().add(fromPermanent));
  app.setDebitedBufferDays(fromBuffer); app.setDebitedPermanentDays(fromPermanent);
 }

 @Transactional
 public void reserveEncashment(LeaveEncashmentApplication app,LeaveType el,int year,BigDecimal amount){
  LeaveBalance b=lock(app.getEmployee().getId(),el.getId(),year);requireActive(b);
  if(b.getUnifiedAvailableDays().compareTo(amount)<0)throw new InsufficientLeaveBalanceException("Insufficient unified EL balance: available "+b.getUnifiedAvailableDays()+", claimed "+amount);
  BigDecimal buffer=amount.min(b.getAvailableBufferDays()),permanent=amount.subtract(buffer);
  b.setReservedBufferDays(b.getReservedBufferDays().add(buffer));b.setReservedDays(b.getReservedDays().add(permanent));app.setUnifiedReservedBufferDays(buffer);app.setUnifiedReservedPermanentDays(permanent);
 }

 @Transactional
 public LeaveLedgerEntry finalizeEncashment(LeaveEncashmentApplication app,LeaveType el,int year,Employee approver){
  LeaveBalance b=lock(app.getEmployee().getId(),el.getId(),year);requireActive(b);BigDecimal buffer=zero(app.getUnifiedReservedBufferDays()),permanent=zero(app.getUnifiedReservedPermanentDays());BigDecimal amount=buffer.add(permanent);
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()),preBuffer=b.getBufferDays();b.setReservedBufferDays(b.getReservedBufferDays().subtract(buffer));b.setBufferDays(b.getBufferDays().subtract(buffer));b.setReservedDays(b.getReservedDays().subtract(permanent));b.setUsedDays(b.getUsedDays().add(permanent));
  LeaveLedgerEntry e=new LeaveLedgerEntry(app.getEmployee(),el,LocalDate.now(),amount.negate(),"Unified EL encashment debit - application "+app.getId(),LeaveLedgerSource.EL_ENCASHMENT_DEBIT);e.setTransactionCategory("EL_ENCASHMENT_DEBIT");e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays()));e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setApproverEmployee(approver);e=ledger.saveAndFlush(e);app.setStatutoryDebitEntry(e);return e;
 }

 @Transactional
 public void releaseEncashment(LeaveEncashmentApplication app,LeaveType el,int year){LeaveBalance b=lock(app.getEmployee().getId(),el.getId(),year);requireActive(b);b.setReservedBufferDays(b.getReservedBufferDays().subtract(zero(app.getUnifiedReservedBufferDays())));b.setReservedDays(b.getReservedDays().subtract(zero(app.getUnifiedReservedPermanentDays())));}

 @Transactional
 public LeaveLedgerEntry debitTerminal(Employee employee,LeaveType type,int year,BigDecimal amount,LocalDate date,String reference){
  LeaveLedgerSource terminalSource="EL".equals(type.getCode())?LeaveLedgerSource.TERMINAL_EL_ENCASHMENT:LeaveLedgerSource.TERMINAL_HPL_ENCASHMENT; // distinct statutory sources: never an ordinary HPL debit, never the in-service EL encashment source
  LeaveBalance b=lock(employee.getId(),type.getId(),year);requireActive(b);if(b.getUnifiedAvailableDays().compareTo(amount)<0)throw new InsufficientLeaveBalanceException("Insufficient statutory balance for terminal settlement");
  BigDecimal buffer="EL".equals(type.getCode())?amount.min(b.getAvailableBufferDays()):ZERO,permanent=amount.subtract(buffer);BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()),preBuffer=b.getBufferDays();b.setBufferDays(b.getBufferDays().subtract(buffer));b.setUsedDays(b.getUsedDays().add(permanent));
  LeaveLedgerEntry e=new LeaveLedgerEntry(employee,type,date,amount.negate(),"Terminal settlement "+reference,terminalSource);e.setTransactionCategory(terminalSource.name());e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays()));e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setSanctionReference(reference);return ledger.saveAndFlush(e);
 }

 @Transactional
 public LeaveLedgerEntry sanction(LeaveApplication app,LeaveType target,BigDecimal amount,Employee approver){
  LeaveBalance b=lock(app.getEmployee().getId(),target.getId(),app.getStartDate().getYear()); requireActive(b);
  BigDecimal buffer=zero(app.getDebitedBufferDays()), permanent=zero(app.getDebitedPermanentDays());
  if(buffer.add(permanent).compareTo(amount)!=0) throw new BusinessRuleViolationException("Statutory reservation allocation is missing or inconsistent");
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()); BigDecimal preBuffer=b.getBufferDays();
  b.setReservedBufferDays(b.getReservedBufferDays().subtract(buffer)); b.setBufferDays(b.getBufferDays().subtract(buffer));
  b.setReservedDays(b.getReservedDays().subtract(permanent)); b.setUsedDays(b.getUsedDays().add(permanent));
  LeaveLedgerSource source="EL".equals(target.getCode())?LeaveLedgerSource.EL_AVAILMENT_DEBIT:
      ("COMMUTED".equals(app.getLeaveType().getCode())?LeaveLedgerSource.COMMUTED_LEAVE_HPL_DEBIT:LeaveLedgerSource.HPL_AVAILMENT_DEBIT);
  LeaveLedgerEntry e=entry(app,target,amount.negate(),source,pre,b.getPermanentBalance().add(b.getBufferDays()),preBuffer,b.getBufferDays(),approver);
  app.setStatutoryDebitEntry(e); return e;
 }

 @Transactional
 public void release(LeaveApplication app,LeaveType target){
  LeaveBalance b=lock(app.getEmployee().getId(),target.getId(),app.getStartDate().getYear()); requireActive(b);
  b.setReservedBufferDays(b.getReservedBufferDays().subtract(zero(app.getDebitedBufferDays())));
  b.setReservedDays(b.getReservedDays().subtract(zero(app.getDebitedPermanentDays())));
 }

 @Transactional
 public LeaveLedgerEntry reverseSanction(LeaveApplication app,LeaveType target,Employee actor){
  if(app.getStatutoryDebitEntry()==null) throw new BusinessRuleViolationException("Posted statutory debit reference is missing");
  LeaveBalance b=lock(app.getEmployee().getId(),target.getId(),app.getStartDate().getYear()); requireActive(b);
  BigDecimal buffer=zero(app.getDebitedBufferDays()), permanent=zero(app.getDebitedPermanentDays());
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()), preBuffer=b.getBufferDays();
  if(b.getUsedDays().compareTo(permanent)<0) throw new BusinessRuleViolationException("Leave reversal would make used balance negative");
  b.setUsedDays(b.getUsedDays().subtract(permanent)); b.setBufferDays(b.getBufferDays().add(buffer));
  LeaveLedgerSource source="EL".equals(target.getCode())?LeaveLedgerSource.EL_AVAILMENT_REVERSAL:
      ("COMMUTED".equals(app.getLeaveType().getCode())?LeaveLedgerSource.COMMUTED_LEAVE_HPL_REVERSAL:LeaveLedgerSource.HPL_AVAILMENT_REVERSAL);
  LeaveLedgerEntry e=new LeaveLedgerEntry(app.getEmployee(),target,app.getStartDate(),buffer.add(permanent),source.name()+" application "+app.getId(),source);
  e.setRelatedLeaveApplication(app);e.setTransactionCategory(source.name());e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays()));e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setSanctionReference("LEAVE-"+app.getId());e.setActorEmployee(actor);e.setReversalOf(app.getStatutoryDebitEntry());return ledger.saveAndFlush(e);
 }
// P3: post-approval correction - linked immutable reversal of the encashment debit (reversal_of = original); the posted debit is never updated.
 @Transactional
 public LeaveLedgerEntry reverseEncashment(LeaveEncashmentApplication app,LeaveType el,Employee actor){
  LeaveLedgerEntry debit=app.getStatutoryDebitEntry(); if(debit==null) throw new BusinessRuleViolationException("Posted statutory debit reference is missing");
  if(app.getReversalLedgerEntry()!=null) throw new BusinessRuleViolationException("ENCASHMENT_ALREADY_REVERSED");
  LeaveBalance b=lock(app.getEmployee().getId(),el.getId(),debit.getEntryDate().getYear()); requireActive(b);
  BigDecimal buffer=zero(app.getUnifiedReservedBufferDays()), permanent=zero(app.getUnifiedReservedPermanentDays());
  if(b.getUsedDays().compareTo(permanent)<0) throw new BusinessRuleViolationException("Encashment reversal would make used balance negative");
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()), preBuffer=b.getBufferDays();
  b.setUsedDays(b.getUsedDays().subtract(permanent)); b.setBufferDays(b.getBufferDays().add(buffer));
  LeaveLedgerEntry e=new LeaveLedgerEntry(app.getEmployee(),el,LocalDate.now(),buffer.add(permanent),"EL encashment reversal - application "+app.getId(),LeaveLedgerSource.EL_ENCASHMENT_REVERSAL);
  e.setTransactionCategory("EL_ENCASHMENT_REVERSAL");e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays()));e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setSanctionReference("ELE-"+app.getId());e.setActorEmployee(actor);e.setReversalOf(debit);
  return ledger.saveAndFlush(e);
 }

 /** P4 post-approval correction of a terminal EL/HPL debit: linked immutable reversal (reversal_of = original); buffer/permanent split is derived from the debit's own pre/post buffer. */
 @Transactional
 public LeaveLedgerEntry reverseTerminal(LeaveLedgerEntry debit,LeaveType type,Employee actor){
  LeaveBalance b=lock(debit.getEmployee().getId(),type.getId(),debit.getEntryDate().getYear()); requireActive(b);
  BigDecimal amount=debit.getDeltaDays().negate(), buffer=zero(debit.getPreBuffer()).subtract(zero(debit.getPostBuffer())), permanent=amount.subtract(buffer);
  if(b.getUsedDays().compareTo(permanent)<0) throw new BusinessRuleViolationException("Terminal reversal would make used balance negative");
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()), preBuffer=b.getBufferDays();
  b.setUsedDays(b.getUsedDays().subtract(permanent)); b.setBufferDays(b.getBufferDays().add(buffer));
  LeaveLedgerSource source="EL".equals(type.getCode())?LeaveLedgerSource.TERMINAL_EL_ENCASH_REVERSAL:LeaveLedgerSource.TERMINAL_HPL_ENCASH_REVERSAL;
  LeaveLedgerEntry e=new LeaveLedgerEntry(debit.getEmployee(),type,LocalDate.now(),amount,"Terminal encashment reversal of ledger entry "+debit.getId(),source);
  e.setTransactionCategory(source.name());e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays()));e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setSanctionReference(debit.getSanctionReference());e.setActorEmployee(actor);e.setReversalOf(debit);
  return ledger.saveAndFlush(e);
 }

 @Transactional
 public LeaveLedgerEntry credit(LeaveBalance b,BigDecimal permanentCredit,BigDecimal bufferCredit,LocalDate date,LeaveLedgerSource source,Long runId,String description){
  requireActive(b); BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()), preBuffer=b.getBufferDays();
  b.setCreditedDays(b.getCreditedDays().add(permanentCredit)); b.setBufferDays(b.getBufferDays().add(bufferCredit));
  LeaveLedgerEntry e=new LeaveLedgerEntry(b.getEmployee(),b.getLeaveType(),date,permanentCredit.add(bufferCredit),description,source);
  e.setTransactionCategory(source.name()); e.setPreBalance(pre); e.setPostBalance(b.getPermanentBalance().add(b.getBufferDays())); e.setPreBuffer(preBuffer);e.setPostBuffer(b.getBufferDays());e.setAccrualRunId(runId);
  return ledger.saveAndFlush(e);
 }

 private LeaveLedgerEntry entry(LeaveApplication app,LeaveType target,BigDecimal delta,LeaveLedgerSource source,BigDecimal pre,BigDecimal post,BigDecimal preBuffer,BigDecimal postBuffer,Employee actor){
  LeaveLedgerEntry e=new LeaveLedgerEntry(app.getEmployee(),target,app.getStartDate(),delta,source.name()+" application "+app.getId(),source);
  e.setRelatedLeaveApplication(app);e.setTransactionCategory(source.name());e.setPreBalance(pre);e.setPostBalance(post);e.setPreBuffer(preBuffer);e.setPostBuffer(postBuffer);e.setSanctionReference("LEAVE-"+app.getId());e.setActorEmployee(actor);e.setApproverEmployee(actor);
  return ledger.saveAndFlush(e);
 }
 private void requireActive(LeaveBalance b){if(b.getAuthorityState()!=LeaveAuthorityState.UNIFIED_ACTIVE)throw new BusinessRuleViolationException("STATUTORY_LEAVE_RECONCILIATION_REQUIRED");}
 private BigDecimal zero(BigDecimal v){return v==null?ZERO:v;}
}
