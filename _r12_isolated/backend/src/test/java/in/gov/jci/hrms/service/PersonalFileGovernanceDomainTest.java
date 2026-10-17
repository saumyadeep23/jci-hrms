package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Focused no-database tests for V138 state guards. */
class PersonalFileGovernanceDomainTest {
 @Test void makerCannotApproveOwnDispositionEvenWhenCalledDirectly() {
  Employee maker=mock(Employee.class); when(maker.getId()).thenReturn(41L);
  EmployeeDocumentDisposition disposition=new EmployeeDocumentDisposition(null,null,maker,DocumentDispositionStatus.PENDING_APPROVAL);
  assertThrows(IllegalArgumentException.class,()->disposition.approve(maker,Instant.now()));
 }
 @Test void rejectionRequiresReasonAndDoesNotBecomeExecutable() {
  Employee maker=mock(Employee.class), checker=mock(Employee.class);when(maker.getId()).thenReturn(41L);when(checker.getId()).thenReturn(42L);
  EmployeeDocumentDisposition disposition=new EmployeeDocumentDisposition(null,null,maker,DocumentDispositionStatus.PENDING_APPROVAL);
  assertThrows(IllegalArgumentException.class,()->disposition.reject(checker," "));
  disposition.reject(checker,"Retain for review");
  assertEquals(DocumentDispositionStatus.REJECTED,disposition.getStatus());
  assertThrows(IllegalStateException.class,disposition::beginExecution);
 }
 @Test void holdCannotBeCreatedWithoutFiniteExpiry() {
  Employee actor=mock(Employee.class); EmployeeDocument document=mock(EmployeeDocument.class);
  assertThrows(IllegalArgumentException.class,()->EmployeeDocumentHold.forDocument(document,actor,"LEGAL","reason",null));
 }
 @Test void executionCannotCompleteWithoutPriorExecutionState() {
  Employee maker=mock(Employee.class); EmployeeDocumentDisposition disposition=new EmployeeDocumentDisposition(null,null,maker,DocumentDispositionStatus.APPROVED);
  assertThrows(IllegalStateException.class,disposition::completeExecution);
 }
}
