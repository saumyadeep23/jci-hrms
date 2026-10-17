package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EsbEventDataDto;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;

/** Non-destructive ESB correction, withdrawal and evidence-reconciliation operations. */
@Service public class EsbCorrectionAndReversalService {
 private final EsbEventLedgerRepository ledger; private final EsbEventEvidenceRepository evidence; private final EmployeeDocumentRepository documents; private final EsbReconciliationQueueRepository queue;
 public EsbCorrectionAndReversalService(EsbEventLedgerRepository ledger,EsbEventEvidenceRepository evidence,EmployeeDocumentRepository documents,EsbReconciliationQueueRepository queue){this.ledger=ledger;this.evidence=evidence;this.documents=documents;this.queue=queue;}
 @Transactional public EsbEventLedger supersedeEvent(Long originalId,EsbEventDataDto corrected,String reason,String approver){
  EsbEventLedger original=requireApproved(originalId);if(corrected==null||reason==null||reason.isBlank()||approver==null||approver.isBlank())throw new IllegalArgumentException("corrected payload, reason and approver are required");
  EsbEventLedger next=new EsbEventLedger(original.getEsbMaster(),original.getPartNumber(),corrected.eventType()==null?original.getEventType():corrected.eventType(),corrected.effectiveDate()==null?original.getEffectiveDate():corrected.effectiveDate(),corrected.eventRank()==null?original.getEventRank():corrected.eventRank(),"CORRECTION",approver);
  next.setParentEvent(original);next.setOrderDate(corrected.orderDate());next.setOrderReference(corrected.orderReference());Map<String,Object> snapshot=new LinkedHashMap<>(corrected.eventSnapshot()==null?Map.of():corrected.eventSnapshot());snapshot.put("correctionReason",reason);snapshot.put("supersedesEventId",originalId);next.setEventSnapshot(snapshot);next.setEvidentiaryStatus(original.getEvidentiaryStatus());next=ledger.save(next);
  copyEvidence(original,next,approver); attachPaths(next,corrected.evidencePaths(),approver,"CORRECTION_EVIDENCE");original.setEventStatus("SUPERSEDED");ledger.save(original);return next;
 }
 @Transactional public EsbEventLedger withdrawSanction(Long eventId,String cancellationRef,LocalDate cancellationDate,String cancellationPath,String approver){
  EsbEventLedger original=requireApproved(eventId);if(cancellationRef==null||cancellationRef.isBlank()||cancellationDate==null||cancellationPath==null||cancellationPath.isBlank()||approver==null||approver.isBlank())throw new IllegalArgumentException("cancellation order reference, date, document and approver are required");
  EsbEventLedger reversal=new EsbEventLedger(original.getEsbMaster(),original.getPartNumber(),original.getEventType(),cancellationDate,original.getEventRank(),"REVERSAL",approver);reversal.setParentEvent(original);reversal.setOrderDate(cancellationDate);reversal.setOrderReference(cancellationRef);reversal.setEventStatus("WITHDRAWN");reversal.setEventSnapshot(Map.of("reversalOfEventId",eventId,"cancellationOrderReference",cancellationRef));reversal=ledger.save(reversal);attachPaths(reversal,List.of(cancellationPath),approver,"CANCELLATION_ORDER");original.setEventStatus("SANCTIONED - WITHDRAWN");ledger.save(original);return reversal;
 }
 @Transactional public String assessEvidenceCompleteness(Long eventId){
  EsbEventLedger event=ledger.findById(eventId).orElseThrow(()->new IllegalArgumentException("ESB event not found: "+eventId));int count=evidence.findByEventLedgerId(eventId).size();String status="NOT_REQUIRED".equals(event.getEvidentiaryStatus())?"NOT_REQUIRED":count==0?"MISSING_REQUIRED_EVIDENCE":"COMPLETE";event.setEvidenceCompletenessStatus(status);ledger.save(event);
  if("MISSING_REQUIRED_EVIDENCE".equals(status)&&!queue.existsByEventIdAndIssueTypeAndStatusIn(eventId,"MISSING_EVIDENCE",List.of("PENDING","IN_REVIEW")))queue.save(new EsbReconciliationQueue(event.getEsbMaster(),event,"MISSING_EVIDENCE","No documentary evidence is linked to this Service Book event."));return status;
 }
 private EsbEventLedger requireApproved(Long id){EsbEventLedger e=ledger.findById(id).orElseThrow(()->new IllegalArgumentException("ESB event not found: "+id));if(!"APPROVED".equals(e.getWorkflowStatus()))throw new IllegalStateException("Only APPROVED ESB events can be corrected or withdrawn");return e;}
 private void copyEvidence(EsbEventLedger from,EsbEventLedger to,String actor){for(EsbEventEvidence old:evidence.findByEventLedgerId(from.getId()))evidence.save(new EsbEventEvidence(to,old.getDocument(),old.getEvidenceType(),actor));}
 private void attachPaths(EsbEventLedger target,List<String> paths,String actor,String type){if(paths==null||paths.isEmpty())return;Long employeeId=target.getEsbMaster().getEmployee().getId();Map<String,EmployeeDocument> known=new HashMap<>();for(EmployeeDocument d:documents.findByEmployeeId(employeeId))known.put(d.getFileS3Key(),d);for(String path:paths){EmployeeDocument d=known.get(path);if(d==null)throw new IllegalArgumentException("Evidence document was not found in the employee ePF: "+path);evidence.save(new EsbEventEvidence(target,d,type,actor));}}
}
