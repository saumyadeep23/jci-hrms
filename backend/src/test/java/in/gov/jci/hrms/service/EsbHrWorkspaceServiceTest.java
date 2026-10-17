package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class EsbHrWorkspaceServiceTest {
 private EsbHrWorkspaceService service(EsbLegacyDraftRepository drafts,EsbReconciliationQueueRepository queue){return new EsbHrWorkspaceService(mock(EmployeeRepository.class),mock(EsbMasterRepository.class),mock(EsbEventLedgerRepository.class),drafts,queue);}
 @Test void approvalQueueExcludesReviewerOwnDrafts(){var drafts=mock(EsbLegacyDraftRepository.class);when(drafts.findByWorkflowStatusAndCreatedByNot(EsbLegacyWorkflowStatus.SUBMITTED,"maker")).thenReturn(List.of());assertThat(service(drafts,mock(EsbReconciliationQueueRepository.class)).getApprovalQueue("maker")).isEmpty();verify(drafts).findByWorkflowStatusAndCreatedByNot(EsbLegacyWorkflowStatus.SUBMITTED,"maker");}
 @Test void resolutionMarksQueueItemResolvedWithActor(){var queue=mock(EsbReconciliationQueueRepository.class);var master=mock(EsbMaster.class);var event=mock(EsbEventLedger.class);var row=new EsbReconciliationQueue(master,event,"MISSING_EVIDENCE","missing order");ReflectionTestUtils.setField(row,"id",4L);when(queue.findById(4L)).thenReturn(Optional.of(row));service(mock(EsbLegacyDraftRepository.class),queue).resolveReconciliationItem(4L,"Order uploaded","hr-checker");assertThat(row.getStatus()).isEqualTo("RESOLVED");assertThat(row.getResolvedBy()).isEqualTo("hr-checker");assertThat(row.getResolvedAtIst()).isNotNull();verify(queue).save(row);}
}
