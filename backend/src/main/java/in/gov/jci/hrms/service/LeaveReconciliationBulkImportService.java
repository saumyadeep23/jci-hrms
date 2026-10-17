package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Predicate;

/**
 * Bulk historical Leave balance import (maker step): preview never persists; import creates RECONCILIATION_REQUIRED records only - it never certifies or activates.
 * A blank/absent balance stays NULL (UNKNOWN, never zero). Employees are identified by Employee Code. Each row is persisted in its own transaction, so one
 * rejected row cannot corrupt or roll back the valid ones, and a retry of the same file reports SKIPPED for records that already exist.
 */
@Service
public class LeaveReconciliationBulkImportService {

 public record ImportRow(String employeeCode,String leaveType,Integer balanceYear,BigDecimal balanceValue,String sourceType,String sourceReference,String sourcePeriod,LocalDate takeOnAsOfDate,String sourceDocumentRef) { }
 public record RowResult(int rowNumber,String employeeCode,String status,String message,Long reconciliationId) { }
 public record ImportResult(List<RowResult> rows,int successCount,int errorCount,int duplicateCount,int skippedCount,long processedAt) { }

 private static final Set<String> SOURCE_TYPES=Set.of("LEGACY_HRMS","MANUAL_LEAVE_CARD","SERVICE_BOOK","CERTIFIED_HR_STATEMENT","OPENING_BALANCE_REGISTER","OTHER_AUTHORIZED_SOURCE");

 private final LeaveBalanceReconciliationRepository reconciliationRepo;
 private final EmployeeRepository employeeRepo;
 private final LeaveTypeRepository leaveTypeRepo;
 private final LeaveReconciliationAuditRepository audit;
 private final PlatformTransactionManager txm;

 public LeaveReconciliationBulkImportService(LeaveBalanceReconciliationRepository reconciliationRepo,EmployeeRepository employeeRepo,LeaveTypeRepository leaveTypeRepo,LeaveReconciliationAuditRepository audit,PlatformTransactionManager txm){
  this.reconciliationRepo=reconciliationRepo; this.employeeRepo=employeeRepo; this.leaveTypeRepo=leaveTypeRepo; this.audit=audit; this.txm=txm;
 }

 public ImportResult preview(List<ImportRow> rows){ return process(rows,null,e->true,false); }
 public ImportResult preview(List<ImportRow> rows,Predicate<Employee> inScope){ return process(rows,null,inScope,false); }
 public ImportResult importBalances(List<ImportRow> rows,Long importedByEmployeeId){ return importBalances(rows,importedByEmployeeId,e->true); }

 public ImportResult importBalances(List<ImportRow> rows,Long importedByEmployeeId,Predicate<Employee> inScope){
  Employee importer=employeeRepo.findById(importedByEmployeeId).orElseThrow(()->new BusinessRuleViolationException("Importer employee not found"));
  return process(rows,importer,inScope,true);
 }

 private ImportResult process(List<ImportRow> rows,Employee importer,Predicate<Employee> inScope,boolean persist){
  List<RowResult> results=new ArrayList<>(); Set<String> seen=new HashSet<>();
  int ok=0,err=0,dup=0,skipped=0;
  for(int i=0;i<rows.size();i++){
   ImportRow row=rows.get(i); int n=i+1;
   String code=row.employeeCode()==null?"":row.employeeCode().trim();
   RowResult r;
   try{ r=handle(n,code,row,seen,importer,inScope,persist); }
   catch(Exception ex){ r=new RowResult(n,code,"ERROR",ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage(),null); }
   results.add(r);
   switch(r.status()){ case "SUCCESS"->ok++; case "DUPLICATE"->dup++; case "SKIPPED"->skipped++; default->err++; }
  }
  return new ImportResult(results,ok,err,dup,skipped,Instant.now().toEpochMilli());
 }

 private RowResult handle(int n,String code,ImportRow row,Set<String> seen,Employee importer,Predicate<Employee> inScope,boolean persist){
  String invalid=validate(row,code);
  if(invalid!=null) return new RowResult(n,code,"ERROR",invalid,null);
  String key=code+"|"+row.leaveType().trim()+"|"+row.balanceYear();
  if(!seen.add(key)) return new RowResult(n,code,"DUPLICATE","Duplicate in this import (employee/leave type/year)",null);
  Optional<Employee> employee=employeeRepo.findByEmployeeCode(code);
  if(employee.isEmpty()) return new RowResult(n,code,"ERROR","Employee not found: "+code,null);
  if(!inScope.test(employee.get())) return new RowResult(n,code,"ERROR","Employee is outside your authorised scope",null);
  Optional<LeaveType> type=leaveTypeRepo.findByCode(row.leaveType().trim());
  if(type.isEmpty()) return new RowResult(n,code,"ERROR","Leave type not found: "+row.leaveType(),null);
  Optional<LeaveBalanceReconciliation> existing=reconciliationRepo.findByEmployeeIdAndLeaveTypeIdAndBalanceYear(employee.get().getId(),type.get().getId(),row.balanceYear());
  if(existing.isPresent()) return new RowResult(n,code,"SKIPPED","A reconciliation already exists for this employee/leave type/year",existing.get().getId());
  if(!persist) return new RowResult(n,code,"SUCCESS","Valid (preview, nothing saved)",null);

  Long id=new TransactionTemplate(txm).execute(s->{
   Instant now=Instant.now();
   LeaveBalanceReconciliation rec=new LeaveBalanceReconciliation(employee.get(),type.get(),row.balanceYear());
   rec.setStatus(LeaveReconciliationStatus.RECONCILIATION_REQUIRED); rec.setPreparedAt(now); rec.setPreparedBy(importer);
   rec.setProposedOpeningBalance(row.balanceValue());
   rec.setSourceType(row.sourceType()); rec.setSourceReference(row.sourceReference()); rec.setSourcePeriod(row.sourcePeriod());
   rec.setTakeOnAsOfDate(row.takeOnAsOfDate()); rec.setSourceDocumentRef(row.sourceDocumentRef()); rec.setImportedAt(now); rec.setImportedBy(importer);
   LeaveBalanceReconciliation saved=reconciliationRepo.saveAndFlush(rec);
   audit.save(new LeaveReconciliationAuditEvent(saved.getId(),"IMPORTED",null,LeaveReconciliationStatus.RECONCILIATION_REQUIRED,importer.getId(),null,row.takeOnAsOfDate(),
    row.balanceValue()==null?"balance UNKNOWN (not supplied)":"balance supplied for certification"));
   return saved.getId();
  });
  return new RowResult(n,code,"SUCCESS","Reconciliation created (RECONCILIATION_REQUIRED); certification and activation are separate steps",id);
 }

 private String validate(ImportRow row,String code){
  if(code.isEmpty()) return "Employee code is required";
  if(row.leaveType()==null||row.leaveType().isBlank()) return "Leave type is required";
  if(!LeaveReconciliationService.STATUTORY_HEADS.contains(row.leaveType().trim())) return "Only EL and HPL are reconciled; CL/RH are calendar-year Leave Card entitlements";
  if(row.balanceYear()==null||row.balanceYear()<2000||row.balanceYear()>2100) return "A valid balance year is required";
  if(row.balanceValue()!=null&&row.balanceValue().signum()<0) return "Balance cannot be negative";
  if(row.balanceValue()!=null&&row.balanceValue().scale()>4) return "Balance allows at most 4 decimal places";
  if(row.sourceType()==null||!SOURCE_TYPES.contains(row.sourceType())) return "Invalid or missing source type: "+row.sourceType();
  if(row.sourceReference()==null||row.sourceReference().isBlank()) return "Source reference is required";
  if(row.sourceReference().length()>255||(row.sourceDocumentRef()!=null&&row.sourceDocumentRef().length()>255)||(row.sourcePeriod()!=null&&row.sourcePeriod().length()>60)) return "Source reference/document/period is too long";
  if(row.takeOnAsOfDate()!=null){
   if(row.takeOnAsOfDate().isAfter(LocalDate.now())) return "Take-on date cannot be in the future";
   if(row.takeOnAsOfDate().getYear()!=row.balanceYear()) return "Take-on date must fall in the balance year";
  }
  return null;
 }
}
