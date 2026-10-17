package in.gov.jci.hrms.service;
import in.gov.jci.hrms.audit.AuditLogRecorder;import in.gov.jci.hrms.entity.*;import in.gov.jci.hrms.exception.BusinessRuleViolationException;import in.gov.jci.hrms.exception.ConcurrencyConflictException;import in.gov.jci.hrms.repository.*;import in.gov.jci.hrms.security.*;import java.time.Instant;import java.util.LinkedHashMap;import java.util.List;import java.util.Map;import java.util.Optional;import java.util.UUID;import org.springframework.security.access.AccessDeniedException;import org.springframework.security.core.Authentication;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;
/**
 * The single Verify/Reject path for ePF documents, initial versions and replacements alike (P1 security contract, frozen). Verifying a PENDING replacement promotes it to CURRENT and
 * supersedes the previous current version in ONE transaction, under a transaction-scoped advisory lock of the logical chain; rejecting a replacement never touches the current version.
 */
@Service public class PersonalFileVerificationService {
 private final EmployeeDocumentRepository documents;private final EmployeeRepository employees;private final RbacSecurity rbac;private final AuditLogRecorder audit;private final CurrentEmployeeResolver currentEmployeeResolver;
 public PersonalFileVerificationService(EmployeeDocumentRepository d,EmployeeRepository e,RbacSecurity r,AuditLogRecorder a,CurrentEmployeeResolver resolver){documents=d;employees=e;rbac=r;audit=a;currentEmployeeResolver=resolver;}
 @Transactional public EmployeeDocument verifyDocument(Long id,Long expected,String remarks,Authentication principal){return decide(id,expected,DocumentVerificationStatus.VERIFIED,remarks,principal);}
 @Transactional public EmployeeDocument rejectDocument(Long id,Long expected,String reason,Authentication principal){if(reason==null||reason.isBlank())throw new BusinessRuleViolationException("PERSONAL_FILE_REJECTION_REASON_REQUIRED");return decide(id,expected,DocumentVerificationStatus.REJECTED,reason.trim(),principal);}
 private EmployeeDocument decide(Long id,Long expected,DocumentVerificationStatus status,String remarks,Authentication p){
  Long actorId=currentEmployeeResolver.currentEmployeeId(p);Employee actor=actorId==null?null:employees.findById(actorId).orElse(null);
  EmployeeDocument d=documents.findById(id).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_NOT_FOUND"));Employee subject=d.getEmployee();
  if(actor==null||actor.getId().equals(subject.getId())||!rbac.hasPermissionInScope(p,RbacPermission.PERSONAL_FILE_VERIFY,subject.getId()))throw new AccessDeniedException("PERSONAL_FILE_VERIFY_DENIED");
  UUID chainId=d.getLogicalDocumentId();
  List<EmployeeDocument> chain=List.of();if(chainId!=null){documents.lockChain(chainId);chain=documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chainId);}   // lock serialises verify/reject/replacement of this logical document; the re-read after the lock is a fresh snapshot
  if(expected==null||!expected.equals(d.getVersion()))throw new ConcurrencyConflictException("PERSONAL_FILE_STALE_DECISION");
  if(d.getVerificationStatus()!=DocumentVerificationStatus.PENDING)throw new IllegalStateException("Document verification is already decided");   // before any supersession side effect
  DocumentVerificationStatus before=d.getVerificationStatus();Instant now=Instant.now();Long decisionId=d.getId();
  EmployeeDocument superseded=null;
  if(status==DocumentVerificationStatus.VERIFIED&&chainId!=null){
   Optional<EmployeeDocument> previous=chain.stream().filter(EmployeeDocument::isCurrentVersion).filter(x->!x.getId().equals(decisionId)).findFirst();
   if(previous.isPresent()){
    superseded=previous.get();
    if(superseded.getVersionNumber()!=null&&d.getVersionNumber()!=null&&superseded.getVersionNumber()>=d.getVersionNumber())throw new ConcurrencyConflictException("PERSONAL_FILE_VERSION_OUT_OF_ORDER");
    superseded.supersede(now);
    documents.saveAndFlush(superseded);   // clear CURRENT on the old version BEFORE the new one is promoted: the partial unique index admits only one current version per chain
   }
  }
  d.decideVerification(status,actor,remarks,now);d=documents.saveAndFlush(d);
  Map<String,Object> after=new LinkedHashMap<>();after.put("status",status.name());after.put("actorEmployeeId",actor.getId());after.put("remarks",remarks==null?"":remarks);after.put("logicalDocumentId",String.valueOf(d.getLogicalDocumentId()));after.put("versionNumber",String.valueOf(d.getVersionNumber()));
  if(superseded!=null)after.put("supersededDocumentId",superseded.getId());
  audit.record("EmployeeDocument",d.getId(),AuditAction.UPDATE,Map.of("action",status==DocumentVerificationStatus.VERIFIED?"DOCUMENT_VERIFY":"DOCUMENT_REJECT","status",before.name(),"subjectEmployeeId",subject.getId()),after);
  if(superseded!=null){
   Map<String,Object> supersededAfter=new LinkedHashMap<>();supersededAfter.put("currentVersion",false);supersededAfter.put("actorEmployeeId",actor.getId());supersededAfter.put("supersededByDocumentId",d.getId());supersededAfter.put("logicalDocumentId",String.valueOf(superseded.getLogicalDocumentId()));supersededAfter.put("versionNumber",String.valueOf(superseded.getVersionNumber()));
   audit.record("EmployeeDocument",superseded.getId(),AuditAction.UPDATE,Map.of("action","DOCUMENT_SUPERSEDE","currentVersion",true,"subjectEmployeeId",subject.getId()),supersededAfter);
  }
  return d;
 }
}
