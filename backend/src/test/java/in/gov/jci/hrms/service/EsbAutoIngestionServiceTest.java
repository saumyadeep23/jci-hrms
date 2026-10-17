package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.EsbAutoIngestionRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class EsbAutoIngestionServiceTest {
 private EsbAutoIngestionService service(EsbMasterRepository masters,EsbEventLedgerRepository ledger,EsbEventEvidenceRepository evidence,EmployeeDocumentRepository documents){return new EsbAutoIngestionService(masters,ledger,evidence,documents);}
 private EsbAutoIngestionRequest request(String type,String status){return new EsbAutoIngestionRequest(7L,type,"SRC-1",status,LocalDate.of(2024,1,2),null,"OO-1",Map.of("source","fixture"),List.of("docs/order.pdf"));}
 @Test void approvedPromotionCreatesPartIiiLedgerAndAllReferencedEvidence(){var masters=mock(EsbMasterRepository.class);var ledger=mock(EsbEventLedgerRepository.class);var evidence=mock(EsbEventEvidenceRepository.class);var docs=mock(EmployeeDocumentRepository.class);var master=mock(EsbMaster.class);var doc=mock(EmployeeDocument.class);when(master.getId()).thenReturn(55L);when(masters.findByEmployeeIdAndActiveTrue(7L)).thenReturn(Optional.of(master));when(ledger.existsByEsbMasterIdAndPartNumberAndSourceModuleAndSourceTransactionId(anyLong(),anyString(),anyString(),anyString())).thenReturn(false);when(ledger.save(any())).thenAnswer(i->i.getArgument(0));when(doc.getFileS3Key()).thenReturn("docs/order.pdf");when(docs.findByEmployeeId(7L)).thenReturn(List.of(doc));var saved=service(masters,ledger,evidence,docs).ingestApprovedEvent(request("PROMOTION","APPROVED"));assertThat(saved.getPartNumber()).isEqualTo("III");assertThat(saved.getSourceModule()).isEqualTo("SYSTEM_AUTO");verify(evidence).save(any(EsbEventEvidence.class));}
 @Test void ltcSanctionPostsToPartV(){var masters=mock(EsbMasterRepository.class);var ledger=mock(EsbEventLedgerRepository.class);var master=mock(EsbMaster.class);when(master.getId()).thenReturn(55L);when(masters.findByEmployeeIdAndActiveTrue(7L)).thenReturn(Optional.of(master));when(ledger.save(any())).thenAnswer(i->i.getArgument(0));var saved=service(masters,ledger,mock(EsbEventEvidenceRepository.class),mock(EmployeeDocumentRepository.class)).ingestApprovedEvent(request("LTC_SANCTION","SANCTIONED"));assertThat(saved.getPartNumber()).isEqualTo("V");}
 @Test void pendingSourceEventIsRejectedBeforeAnyWrite(){var ledger=mock(EsbEventLedgerRepository.class);assertThatThrownBy(()->service(mock(EsbMasterRepository.class),ledger,mock(EsbEventEvidenceRepository.class),mock(EmployeeDocumentRepository.class)).ingestApprovedEvent(request("PROMOTION","PENDING"))).isInstanceOf(IllegalArgumentException.class);verifyNoInteractions(ledger);}
}
