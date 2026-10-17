package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.ConflictOfInterestException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Maker/checker workflow for historical service-book digitisation. */
@Service
public class EsbLegacyDigitisationService {
 private final EsbMasterRepository masters; private final EsbLegacyDraftRepository drafts; private final EsbLegacyDraftEvidenceRepository draftEvidence; private final EsbEventLedgerRepository ledger; private final EsbEventEvidenceRepository ledgerEvidence;
 public EsbLegacyDigitisationService(EsbMasterRepository masters,EsbLegacyDraftRepository drafts,EsbLegacyDraftEvidenceRepository draftEvidence,EsbEventLedgerRepository ledger,EsbEventEvidenceRepository ledgerEvidence){this.masters=masters;this.drafts=drafts;this.draftEvidence=draftEvidence;this.ledger=ledger;this.ledgerEvidence=ledgerEvidence;}
 @Transactional public EsbLegacyDraft createLegacyDraft(Long masterId,String partNumber,String category,Integer rank,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> eventData,String evidentiaryStatus,String createdBy){
  if(createdBy==null||createdBy.isBlank())throw new IllegalArgumentException("createdBy is required");
  EsbMaster master=masters.findById(masterId).orElseThrow(()->new IllegalArgumentException("Service Book not found: "+masterId));
  return drafts.save(new EsbLegacyDraft(master,partNumber,category,rank,effectiveDate,orderDate,orderReference,eventData,evidentiaryStatus,createdBy.trim()));
 }
 @Transactional public void submitLegacyDraft(Long draftId,String submitterId){
  EsbLegacyDraft draft=draft(draftId); List<EsbLegacyDraftEvidence> evidence=draftEvidence.findByDraftId(draftId);
  if("VI".equals(draft.getPartNumber())) { if(evidence.stream().noneMatch(EsbLegacyDraftEvidence::isOpeningLeaveBalanceSheet)) throw new IllegalStateException("Part VI legacy leave requires the master Opening Leave Balance Sheet PDF"); }
  else if(evidence.isEmpty()) throw new IllegalStateException("Legacy events outside Part VI require at least one attached document");
  draft.submit(submitterId); drafts.save(draft);
 }
 @Transactional public void approveLegacyDraft(Long draftId,String reviewerId){
  EsbLegacyDraft draft=draft(draftId); if(draft.getCreatedBy().equals(reviewerId))throw new ConflictOfInterestException("A creator cannot approve their own ESB legacy draft");
  List<EsbLegacyDraftEvidence> attachments=draftEvidence.findByDraftId(draftId);
  EsbEventLedger committed=new EsbEventLedger(draft.getEsbMaster(),draft.getPartNumber(),draft.getEventCategory(),draft.getEffectiveDate(),draft.getEventRank(),"LEGACY_MANUAL",draft.getCreatedBy());
  committed.setOrderDate(draft.getOrderDate()); committed.setOrderReference(draft.getOrderReference()); committed.setEventSnapshot(draft.getEventData()); committed.setEvidentiaryStatus(draft.getEvidentiaryStatus()); committed.setSourceModule("MANUAL_LEGACY");
  committed=ledger.save(committed); for(EsbLegacyDraftEvidence attachment:attachments)ledgerEvidence.save(new EsbEventEvidence(committed,attachment.getDocument(),attachment.getEvidenceType(),reviewerId));
  draft.approve(reviewerId); drafts.save(draft);
 }
 @Transactional public void returnLegacyDraft(Long draftId,String reviewerId,String reason){if(reason==null||reason.isBlank())throw new IllegalArgumentException("return reason is required"); EsbLegacyDraft draft=draft(draftId);if(draft.getCreatedBy().equals(reviewerId))throw new ConflictOfInterestException("A creator cannot review their own ESB legacy draft");draft.returnForCorrection(reviewerId,reason.trim());drafts.save(draft);}
 private EsbLegacyDraft draft(Long id){return drafts.findById(id).orElseThrow(()->new IllegalArgumentException("Legacy draft not found: "+id));}
}
