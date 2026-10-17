package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*; import in.gov.jci.hrms.exception.BusinessRuleViolationException; import in.gov.jci.hrms.repository.*; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal; import java.time.LocalDate;
@Service
public class ElBufferReconciliationService {
 private static final BigDecimal CAP=new BigDecimal("300"); private final LeaveBalanceRepository balances; private final LeaveLedgerEntryRepository ledger; private final StatutoryLeaveReconciliationRunRepository runs;
 public ElBufferReconciliationService(LeaveBalanceRepository b,LeaveLedgerEntryRepository l,StatutoryLeaveReconciliationRunRepository r){balances=b;ledger=l;runs=r;}
 @Transactional public void reconcile(Long employeeId,Long elTypeId,int year,short half,LocalDate date){
  if(runs.existsByEmployeeIdAndLeaveTypeIdAndCycleYearAndHalfYear(employeeId,elTypeId,year,half))return;
  LeaveBalance b=balances.findForUpdate(employeeId,elTypeId,year).orElseThrow(()->new BusinessRuleViolationException("EL projection missing")); if(b.getAuthorityState()!=LeaveAuthorityState.UNIFIED_ACTIVE)throw new BusinessRuleViolationException("STATUTORY_LEAVE_RECONCILIATION_REQUIRED");
  if(b.getReservedBufferDays().signum()!=0)throw new BusinessRuleViolationException("Cannot reconcile EL buffer while reservations remain");
  BigDecimal pre=b.getPermanentBalance().add(b.getBufferDays()),preBuffer=b.getBufferDays(); BigDecimal capacity=CAP.subtract(b.getPermanentBalance()).max(BigDecimal.ZERO); BigDecimal merge=b.getBufferDays().min(capacity); BigDecimal lapse=b.getBufferDays().subtract(merge);
  b.setCreditedDays(b.getCreditedDays().add(merge));b.setBufferDays(BigDecimal.ZERO);
  LeaveLedgerEntry e=new LeaveLedgerEntry(b.getEmployee(),b.getLeaveType(),date,lapse.negate(),"EL half-year buffer reconciliation: merged "+merge+", lapsed "+lapse,lapse.signum()>0?LeaveLedgerSource.EL_BUFFER_LAPSE:LeaveLedgerSource.EL_BUFFER_RECONCILIATION);
  e.setTransactionCategory(e.getSource().name());e.setPreBalance(pre);e.setPostBalance(b.getPermanentBalance());e.setPreBuffer(preBuffer);e.setPostBuffer(BigDecimal.ZERO);e=ledger.saveAndFlush(e);
  runs.saveAndFlush(new StatutoryLeaveReconciliationRun(b,year,half,merge,lapse,e));
 }
}
