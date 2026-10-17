package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EsbAutoIngestionRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Single guarded entry point for approved authoritative-module postings. */
@Service
public class EsbAutoIngestionService {
 private record Route(String part,int rank){};
 private static final Map<String,Route> ROUTES=Map.ofEntries(Map.entry("PROMOTION",new Route("III",3)),Map.entry("POSTING",new Route("IV",6)),Map.entry("PAY_FIXATION",new Route("III",3)),Map.entry("INCREMENT",new Route("III",5)),Map.entry("LTC_SANCTION",new Route("V",6)),Map.entry("DISCIPLINARY_PENALTY",new Route("III",7)),Map.entry("LEAVE_ACCRUAL",new Route("VI",6)),Map.entry("EOL",new Route("VI",6)),Map.entry("HIGHER_QUALIFICATION",new Route("II",8)));
 private final EsbMasterRepository masters; private final EsbEventLedgerRepository ledger; private final EsbEventEvidenceRepository evidence; private final EmployeeDocumentRepository documents;
 public EsbAutoIngestionService(EsbMasterRepository masters,EsbEventLedgerRepository ledger,EsbEventEvidenceRepository evidence,EmployeeDocumentRepository documents){this.masters=masters;this.ledger=ledger;this.evidence=evidence;this.documents=documents;}
 @Transactional public EsbEventLedger ingestApprovedEvent(EsbAutoIngestionRequest r){
  if(r==null||r.employeeId()==null||r.eventType()==null||r.sourceTransactionId()==null||r.effectiveDate()==null)throw new IllegalArgumentException("employee, event type, source transaction and effective date are required");
  if(!Set.of("APPROVED","SANCTIONED").contains(r.sourceStatus()))throw new IllegalArgumentException("Only APPROVED or SANCTIONED source events may be ingested");
  if(Set.of("PENDING_CHARGE_SHEET","ONGOING_VIGILANCE","EXONERATED").contains(r.eventType()))throw new IllegalArgumentException("Restricted or exonerated disciplinary matters are never Service Book events");
  Route route=Optional.ofNullable(ROUTES.get(r.eventType())).orElseThrow(()->new IllegalArgumentException("Unsupported ESB auto event type: "+r.eventType()));
  EsbMaster master=masters.findByEmployeeIdAndActiveTrue(r.employeeId()).orElseThrow(()->new IllegalArgumentException("Active Service Book not found for employee "+r.employeeId()));
  if(ledger.existsByEsbMasterIdAndPartNumberAndSourceModuleAndSourceTransactionId(master.getId(),route.part,"SYSTEM_AUTO",r.sourceTransactionId()))throw new IllegalStateException("Source event is already ingested for this Service Book Part");
  EsbEventLedger entry=new EsbEventLedger(master,route.part,r.eventType(),r.effectiveDate(),route.rank,"SYSTEM_AUTO","SYSTEM_AUTO");entry.setOrderDate(r.orderDate());entry.setOrderReference(r.orderReference());entry.setSourceModule("SYSTEM_AUTO");entry.setSourceTransactionId(r.sourceTransactionId());entry.setEventSnapshot(r.sourcePayload());entry=ledger.save(entry);
  Set<String> uris=r.documentUris()==null?Set.of():new HashSet<>(r.documentUris()); if(!uris.isEmpty()) for(EmployeeDocument d:documents.findByEmployeeId(r.employeeId()))if(uris.contains(d.getFileS3Key()))evidence.save(new EsbEventEvidence(entry,d,"SOURCE_DOCUMENT","SYSTEM_AUTO"));
  return entry;
 }
}
