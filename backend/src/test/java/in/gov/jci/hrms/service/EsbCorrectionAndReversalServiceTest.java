package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.EsbEventDataDto;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class EsbCorrectionAndReversalServiceTest {
 private EsbEventLedger original(EsbMaster master){var e=new EsbEventLedger(master,"V","LTC_SANCTION",LocalDate.of(2024,1,1),6,"SYSTEM_AUTO","system");ReflectionTestUtils.setField(e,"id",10L);return e;}
 private EsbCorrectionAndReversalService service(EsbEventLedgerRepository l,EsbEventEvidenceRepository e,EmployeeDocumentRepository d,EsbReconciliationQueueRepository q){return new EsbCorrectionAndReversalService(l,e,d,q);}
 @Test void supersessionLinksChildAndMarksOriginalSuperseded(){var l=mock(EsbEventLedgerRepository.class);var ev=mock(EsbEventEvidenceRepository.class);var master=mock(EsbMaster.class);var original=original(master);when(l.findById(10L)).thenReturn(Optional.of(original));when(l.save(any())).thenAnswer(i->i.getArgument(0));when(ev.findByEventLedgerId(anyLong())).thenReturn(List.of());var child=service(l,ev,mock(EmployeeDocumentRepository.class),mock(EsbReconciliationQueueRepository.class)).supersedeEvent(10L,new EsbEventDataDto("LTC_SANCTION",LocalDate.of(2024,2,1),6,null,null,Map.of(),List.of()),"date corrected","approver");assertThat(original.getEventStatus()).isEqualTo("SUPERSEDED");assertThat(child.getParentEvent()).isSameAs(original);}
 @Test void withdrawalCreatesExplicitWithdrawnReversalAndAttachesCancellationOrder(){var l=mock(EsbEventLedgerRepository.class);var ev=mock(EsbEventEvidenceRepository.class);var docs=mock(EmployeeDocumentRepository.class);var master=mock(EsbMaster.class);var employee=mock(Employee.class);when(master.getEmployee()).thenReturn(employee);when(employee.getId()).thenReturn(7L);var original=original(master);when(l.findById(10L)).thenReturn(Optional.of(original));when(l.save(any())).thenAnswer(i->i.getArgument(0));var doc=mock(EmployeeDocument.class);when(doc.getFileS3Key()).thenReturn("cancel.pdf");when(docs.findByEmployeeId(7L)).thenReturn(List.of(doc));var reversal=service(l,ev,docs,mock(EsbReconciliationQueueRepository.class)).withdrawSanction(10L,"CAN-1",LocalDate.of(2024,3,1),"cancel.pdf","approver");assertThat(reversal.getEventStatus()).isEqualTo("WITHDRAWN");assertThat(original.getEventStatus()).isEqualTo("SANCTIONED - WITHDRAWN");verify(ev).save(any(EsbEventEvidence.class));}
 @Test void missingEvidenceIsQueuedForReconciliation(){var l=mock(EsbEventLedgerRepository.class);var ev=mock(EsbEventEvidenceRepository.class);var queue=mock(EsbReconciliationQueueRepository.class);var master=mock(EsbMaster.class);var event=original(master);when(l.findById(10L)).thenReturn(Optional.of(event));when(ev.findByEventLedgerId(10L)).thenReturn(List.of());when(queue.existsByEventIdAndIssueTypeAndStatusIn(anyLong(),anyString(),any())).thenReturn(false);assertThat(service(l,ev,mock(EmployeeDocumentRepository.class),queue).assessEvidenceCompleteness(10L)).isEqualTo("MISSING_REQUIRED_EVIDENCE");assertThat(event.getEvidenceCompletenessStatus()).isEqualTo("MISSING_REQUIRED_EVIDENCE");verify(queue).save(any(EsbReconciliationQueue.class));}
}
