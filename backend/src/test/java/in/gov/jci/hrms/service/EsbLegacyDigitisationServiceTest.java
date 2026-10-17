package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.ConflictOfInterestException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EsbLegacyDigitisationServiceTest {
 private EsbLegacyDraftRepository drafts; private EsbLegacyDraftEvidenceRepository evidence; private EsbEventLedgerRepository ledger; private EsbEventEvidenceRepository ledgerEvidence; private EsbLegacyDigitisationService service; private EsbMaster master;
 @BeforeEach void setUp(){EsbMasterRepository masters=mock(EsbMasterRepository.class);drafts=mock(EsbLegacyDraftRepository.class);evidence=mock(EsbLegacyDraftEvidenceRepository.class);ledger=mock(EsbEventLedgerRepository.class);ledgerEvidence=mock(EsbEventEvidenceRepository.class);service=new EsbLegacyDigitisationService(masters,drafts,evidence,ledger,ledgerEvidence);master=mock(EsbMaster.class);}
 private EsbLegacyDraft draft(String part,String creator){return new EsbLegacyDraft(master,part,"PROMOTION",3,LocalDate.of(2020,1,1),null,null,Map.of("pay","100"),"OFFICE_ORDER_VERIFIED",creator);}
 @Test void creatorCannotApproveOwnDraft(){EsbLegacyDraft d=draft("III","maker");when(drafts.findById(1L)).thenReturn(java.util.Optional.of(d));assertThatThrownBy(()->service.approveLegacyDraft(1L,"maker")).isInstanceOf(ConflictOfInterestException.class);}
 @Test void nonLeaveDraftCannotBeSubmittedWithoutDocument(){EsbLegacyDraft d=draft("III","maker");when(drafts.findById(1L)).thenReturn(java.util.Optional.of(d));when(evidence.findByDraftId(1L)).thenReturn(List.of());assertThatThrownBy(()->service.submitLegacyDraft(1L,"maker")).hasMessageContaining("require at least one attached document");}
 @Test void partViDraftSubmitsWithMasterOpeningBalanceSheet(){EsbLegacyDraft d=draft("VI","maker");EsbLegacyDraftEvidence sheet=mock(EsbLegacyDraftEvidence.class);when(sheet.isOpeningLeaveBalanceSheet()).thenReturn(true);when(drafts.findById(1L)).thenReturn(java.util.Optional.of(d));when(evidence.findByDraftId(1L)).thenReturn(List.of(sheet));service.submitLegacyDraft(1L,"maker");assertThat(d.getWorkflowStatus()).isEqualTo(EsbLegacyWorkflowStatus.SUBMITTED);}
 @Test void submittedDraftCommitsLedgerAndEvidenceOnIndependentApproval(){EsbLegacyDraft d=draft("III","maker");d.submit("maker");EmployeeDocument document=mock(EmployeeDocument.class);EsbLegacyDraftEvidence attachment=new EsbLegacyDraftEvidence(d,document,"OFFICE_ORDER",false,"maker");when(drafts.findById(1L)).thenReturn(java.util.Optional.of(d));when(evidence.findByDraftId(1L)).thenReturn(List.of(attachment));when(ledger.save(any(EsbEventLedger.class))).thenAnswer(i->i.getArgument(0));service.approveLegacyDraft(1L,"reviewer");assertThat(d.getWorkflowStatus()).isEqualTo(EsbLegacyWorkflowStatus.APPROVED);var committed=org.mockito.ArgumentCaptor.forClass(EsbEventLedger.class);verify(ledger).save(committed.capture());assertThat(committed.getValue().getSourceModule()).isEqualTo("MANUAL_LEGACY");verify(ledgerEvidence).save(any(EsbEventEvidence.class));}
}
