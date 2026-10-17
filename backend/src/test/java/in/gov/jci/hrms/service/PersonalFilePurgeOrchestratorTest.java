package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PersonalFilePurgeOrchestratorTest {
 @Test void priorCommittedAttemptReconcilesAlreadyAbsentWithSameOperation() throws Exception {
  EmployeeDocumentDispositionRepository dispositions=mock(EmployeeDocumentDispositionRepository.class); EmployeeRepository employees=mock(EmployeeRepository.class); PersonalFileRetentionEvaluationService retention=mock(PersonalFileRetentionEvaluationService.class); PersonalFileHoldService holds=mock(PersonalFileHoldService.class); PersonalFilePurgeAttemptService attempts=mock(PersonalFilePurgeAttemptService.class); DocumentStorageService storage=mock(DocumentStorageService.class); RbacSecurity rbac=mock(RbacSecurity.class); AuditLogRecorder audit=mock(AuditLogRecorder.class);
  PersonalFilePurgeOrchestrator service=new PersonalFilePurgeOrchestrator(dispositions,employees,retention,holds,attempts,storage,rbac,audit);
  Employee subject=mock(Employee.class), maker=mock(Employee.class), checker=mock(Employee.class), executor=mock(Employee.class);when(subject.getId()).thenReturn(7L);when(maker.getId()).thenReturn(8L);when(checker.getId()).thenReturn(9L);
  EmployeeDocument document=mock(EmployeeDocument.class);when(document.getId()).thenReturn(11L);when(document.getEmployee()).thenReturn(subject);when(document.getFileS3Key()).thenReturn("canonical-only-key");when(document.lifecycleState()).thenReturn(DocumentLifecycleState.CURRENT_VERIFIED);
  EmployeeDocumentDisposition disposition=mock(EmployeeDocumentDisposition.class);when(disposition.getDocument()).thenReturn(document);when(disposition.getStatus()).thenReturn(DocumentDispositionStatus.EXECUTING);when(disposition.getRequestedBy()).thenReturn(maker);when(disposition.getApprovedBy()).thenReturn(checker);when(dispositions.findById(22L)).thenReturn(Optional.of(disposition));
  when(employees.findById(10L)).thenReturn(Optional.of(executor));when(rbac.hasPermissionInScope(any(),eq(RbacPermission.PERSONAL_FILE_PURGE_EXECUTE),eq(7L))).thenReturn(true);when(attempts.find(any())).thenReturn(Optional.of(mock(EmployeeDocumentPurgeAttempt.class)));
  EmployeeDocumentRetentionApplication application=mock(EmployeeDocumentRetentionApplication.class);when(application.getEligibilityStatus()).thenReturn(RetentionApplicationStatus.DISPOSITION_ELIGIBLE);when(retention.evaluate(eq(11L),any(LocalDate.class))).thenReturn(application);when(holds.activeFor(document)).thenReturn(List.of());
  UUID op=UUID.randomUUID();when(storage.purge(any())).thenReturn(new DocumentStorageService.PurgeResult(DocumentStorageService.PurgeOutcome.ALREADY_ABSENT,op));
  JwtAuthenticationToken auth=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","none").claim("employee_id",10L).subject("tester").build());
  assertEquals(DocumentStorageService.PurgeOutcome.ALREADY_ABSENT,service.execute(22L,op,auth).outcome());
  verify(attempts).begin(22L,op,executor);verify(attempts).finish(op,DocumentPurgeStorageOutcome.ALREADY_ABSENT,null);verify(attempts,never()).finish(op,DocumentPurgeStorageOutcome.FAILED_TERMINAL,"UNEXPLAINED_STORAGE_ABSENCE");
 }
 @Test void unexplainedAlreadyAbsentFailsClosedAndNeverRecordsPurgeSuccess() throws Exception {
  EmployeeDocumentDispositionRepository dispositions=mock(EmployeeDocumentDispositionRepository.class); EmployeeRepository employees=mock(EmployeeRepository.class); PersonalFileRetentionEvaluationService retention=mock(PersonalFileRetentionEvaluationService.class); PersonalFileHoldService holds=mock(PersonalFileHoldService.class); PersonalFilePurgeAttemptService attempts=mock(PersonalFilePurgeAttemptService.class); DocumentStorageService storage=mock(DocumentStorageService.class); RbacSecurity rbac=mock(RbacSecurity.class); AuditLogRecorder audit=mock(AuditLogRecorder.class);
  PersonalFilePurgeOrchestrator service=new PersonalFilePurgeOrchestrator(dispositions,employees,retention,holds,attempts,storage,rbac,audit);
  Employee subject=mock(Employee.class), maker=mock(Employee.class), checker=mock(Employee.class), executor=mock(Employee.class);when(subject.getId()).thenReturn(7L);when(maker.getId()).thenReturn(8L);when(checker.getId()).thenReturn(9L);
  EmployeeDocument document=mock(EmployeeDocument.class);when(document.getId()).thenReturn(11L);when(document.getEmployee()).thenReturn(subject);when(document.getFileS3Key()).thenReturn("canonical-only-key");when(document.lifecycleState()).thenReturn(DocumentLifecycleState.CURRENT_VERIFIED);
  EmployeeDocumentDisposition disposition=mock(EmployeeDocumentDisposition.class);when(disposition.getDocument()).thenReturn(document);when(disposition.getStatus()).thenReturn(DocumentDispositionStatus.APPROVED);when(disposition.getRequestedBy()).thenReturn(maker);when(disposition.getApprovedBy()).thenReturn(checker);when(dispositions.findById(22L)).thenReturn(Optional.of(disposition));
  when(employees.findById(10L)).thenReturn(Optional.of(executor));when(rbac.hasPermissionInScope(any(),eq(RbacPermission.PERSONAL_FILE_PURGE_EXECUTE),eq(7L))).thenReturn(true);when(attempts.find(any())).thenReturn(Optional.empty());
  EmployeeDocumentRetentionApplication application=mock(EmployeeDocumentRetentionApplication.class);when(application.getEligibilityStatus()).thenReturn(RetentionApplicationStatus.DISPOSITION_ELIGIBLE);when(retention.evaluate(eq(11L),any(LocalDate.class))).thenReturn(application);when(holds.activeFor(document)).thenReturn(List.of());
  UUID op=UUID.randomUUID();when(storage.purge(any())).thenReturn(new DocumentStorageService.PurgeResult(DocumentStorageService.PurgeOutcome.ALREADY_ABSENT,op));
  JwtAuthenticationToken auth=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","none").claim("employee_id",10L).subject("tester").build());
  assertThrows(IllegalStateException.class,()->service.execute(22L,op,auth));
  verify(attempts).begin(22L,op,executor);verify(attempts).finish(op,DocumentPurgeStorageOutcome.FAILED_TERMINAL,"UNEXPLAINED_STORAGE_ABSENCE");verify(attempts,never()).finish(op,DocumentPurgeStorageOutcome.PURGED,null);
 }
}
