package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacSecurity;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Deterministic P4-C retention and canonical-hold applicability coverage. */
class PersonalFileRetentionAndHoldTest {
 @Test void retentionDueEstablishesEligibilityButCalculatorHasNoStorageDependency() {
  RetentionCalculator calculator=new RetentionCalculator();
  RetentionCalculation due=calculator.calculate(RetentionMode.FINITE,RetentionBasis.DOCUMENT_DATE,1,RetentionUnit.DAYS,null,LocalDate.of(2020,1,1),null,null,null,null,false,LocalDate.of(2020,1,3));
  assertEquals("RETENTION_EXPIRED",due.status());assertEquals(LocalDate.of(2020,1,2),due.retentionUntil());
 }
 @Test void missingRetentionBasisDateFailsClosed() {
  RetentionCalculation result=new RetentionCalculator().calculate(RetentionMode.FINITE,RetentionBasis.DOCUMENT_DATE,1,RetentionUnit.YEARS,LocalDate.now(),null,null,null,null,null,false,LocalDate.now());
  assertEquals("CONFIGURATION_EXCEPTION",result.status());assertNull(result.retentionUntil());
 }
 @Test void permanentRetentionIsNeverDispositionDue() {
  RetentionCalculation result=new RetentionCalculator().calculate(RetentionMode.PERMANENT,RetentionBasis.UPLOAD_DATE,null,null,LocalDate.now(),null,null,null,null,null,false,LocalDate.now());
  assertEquals("PERMANENT",result.status());assertNull(result.retentionUntil());
 }
 @Test void activeHoldsAreResolvedFromCanonicalDocumentEmployeeAndType() {
  EmployeeDocumentHoldRepository holds=mock(EmployeeDocumentHoldRepository.class); PersonalFileHoldService service=new PersonalFileHoldService(holds,mock(EmployeeDocumentRepository.class),mock(EmployeeRepository.class),mock(DocumentTypeRepository.class),mock(RbacSecurity.class),mock(AuditLogRecorder.class));
  Employee employee=mock(Employee.class);when(employee.getId()).thenReturn(7L);DocumentType type=mock(DocumentType.class);when(type.getId()).thenReturn(9L);EmployeeDocument document=mock(EmployeeDocument.class);when(document.getId()).thenReturn(11L);when(document.getEmployee()).thenReturn(employee);when(document.getDocumentType()).thenReturn(type);
  EmployeeDocumentHold byDocument=mock(EmployeeDocumentHold.class),byEmployee=mock(EmployeeDocumentHold.class),byType=mock(EmployeeDocumentHold.class);
  when(holds.findByTargetDocumentIdAndStatusAndExpiresAtAfter(eq(11L),eq(DocumentHoldStatus.ACTIVE),any())).thenReturn(List.of(byDocument));when(holds.findByTargetEmployeeIdAndStatusAndExpiresAtAfter(eq(7L),eq(DocumentHoldStatus.ACTIVE),any())).thenReturn(List.of(byEmployee));when(holds.findByTargetDocumentTypeIdAndStatusAndExpiresAtAfter(eq(9L),eq(DocumentHoldStatus.ACTIVE),any())).thenReturn(List.of(byType));
  assertEquals(List.of(byDocument,byEmployee,byType),service.activeFor(document));
 }
}
