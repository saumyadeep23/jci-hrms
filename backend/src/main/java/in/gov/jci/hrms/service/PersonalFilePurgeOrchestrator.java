package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** The only application service permitted to cross from governed disposition to storage purge. */
@Service
public class PersonalFilePurgeOrchestrator {
 private final EmployeeDocumentDispositionRepository dispositions; private final EmployeeRepository employees; private final PersonalFileRetentionEvaluationService retention; private final PersonalFileHoldService holds; private final PersonalFilePurgeAttemptService attempts; private final DocumentStorageService storage; private final RbacSecurity rbac; private final AuditLogRecorder audit;
 public PersonalFilePurgeOrchestrator(EmployeeDocumentDispositionRepository dispositions,EmployeeRepository employees,PersonalFileRetentionEvaluationService retention,PersonalFileHoldService holds,PersonalFilePurgeAttemptService attempts,DocumentStorageService storage,RbacSecurity rbac,AuditLogRecorder audit){this.dispositions=dispositions;this.employees=employees;this.retention=retention;this.holds=holds;this.attempts=attempts;this.storage=storage;this.rbac=rbac;this.audit=audit;}
 public DocumentStorageService.PurgeResult execute(Long dispositionId,UUID operationId,Authentication auth) {
  EmployeeDocumentDisposition disposition=dispositions.findById(dispositionId).orElseThrow(()->new IllegalArgumentException("Disposition not found")); EmployeeDocument document=disposition.getDocument(); Employee executor=actor(auth);
  if(!rbac.hasPermissionInScope(auth,RbacPermission.PERSONAL_FILE_PURGE_EXECUTE,document.getEmployee().getId()))throw new org.springframework.security.access.AccessDeniedException("Purge execution authority is not granted");
  boolean priorAttempt=attempts.find(operationId).isPresent();
  if(disposition.getStatus()!=DocumentDispositionStatus.APPROVED&&disposition.getStatus()!=DocumentDispositionStatus.EXECUTION_FAILED_RETRYABLE&&!(priorAttempt&&disposition.getStatus()==DocumentDispositionStatus.EXECUTING))throw new IllegalStateException("Disposition is not approved for execution");
  if(disposition.getApprovedBy()==null||disposition.getApprovedBy().getId().equals(disposition.getRequestedBy().getId()))throw new IllegalStateException("Invalid maker-checker approval");
  if(document.lifecycleState()!=DocumentLifecycleState.CURRENT_VERIFIED)throw new IllegalStateException("Document lifecycle prevents purge");
  if(retention.evaluate(document.getId(),LocalDate.now()).getEligibilityStatus()!=RetentionApplicationStatus.DISPOSITION_ELIGIBLE)throw new IllegalStateException("Document is no longer eligible for disposition");
  if(!holds.activeFor(document).isEmpty())throw new IllegalStateException("Active hold prevents purge");
  // begin is REQUIRES_NEW: durable attempt and EXECUTING state commit before storage is touched.
  attempts.begin(dispositionId,operationId,executor); audit.record("EmployeeDocumentDisposition",dispositionId,AuditAction.UPDATE,null,Map.of("event",priorAttempt?"PURGE_RECONCILIATION_STARTED":"PURGE_STARTED"));
  try { DocumentStorageService.PurgeResult result=storage.purge(new DocumentStorageService.PurgeRequest(document.getFileS3Key(),operationId)); if(result.outcome()==DocumentStorageService.PurgeOutcome.ALREADY_ABSENT&&!priorAttempt){attempts.finish(operationId,DocumentPurgeStorageOutcome.FAILED_TERMINAL,"UNEXPLAINED_STORAGE_ABSENCE");audit.record("EmployeeDocumentDisposition",dispositionId,AuditAction.UPDATE,null,Map.of("event","PURGE_INTEGRITY_EXCEPTION","code","UNEXPLAINED_STORAGE_ABSENCE"));throw new IllegalStateException("Storage object was absent without prior governed purge evidence");} DocumentPurgeStorageOutcome outcome=result.outcome()==DocumentStorageService.PurgeOutcome.PURGED?DocumentPurgeStorageOutcome.PURGED:DocumentPurgeStorageOutcome.ALREADY_ABSENT; attempts.finish(operationId,outcome,null);audit.record("EmployeeDocumentDisposition",dispositionId,AuditAction.UPDATE,null,Map.of("event","APPLICATION_OBJECT_PURGED","outcome",outcome.name()));return result; }
  catch(IOException ex){attempts.finish(operationId,DocumentPurgeStorageOutcome.FAILED_RETRYABLE,"STORAGE_IO_FAILURE");audit.record("EmployeeDocumentDisposition",dispositionId,AuditAction.UPDATE,null,Map.of("event","PURGE_FAILED","code","STORAGE_IO_FAILURE"));throw new IllegalStateException("Application object purge could not be completed",ex);}
 }
 private Employee actor(Authentication a){Long id=in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(a);if(id==null)throw new org.springframework.security.access.AccessDeniedException("Authenticated employee is required");return employees.findById(id).orElseThrow(()->new org.springframework.security.access.AccessDeniedException("Authenticated employee is unavailable"));}
}
