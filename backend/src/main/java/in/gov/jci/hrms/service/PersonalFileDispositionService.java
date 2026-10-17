package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import jakarta.transaction.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.Instant;
import java.util.Map;

/** Maker/checker workflow; it deliberately contains no storage operation. */
@Service
public class PersonalFileDispositionService {
 private final EmployeeDocumentRepository documents; private final EmployeeRepository employees; private final EmployeeDocumentDispositionRepository dispositions; private final PersonalFileRetentionEvaluationService retention; private final PersonalFileHoldService holds; private final RbacSecurity rbac; private final AuditLogRecorder audit;
 public PersonalFileDispositionService(EmployeeDocumentRepository documents,EmployeeRepository employees,EmployeeDocumentDispositionRepository dispositions,PersonalFileRetentionEvaluationService retention,PersonalFileHoldService holds,RbacSecurity rbac,AuditLogRecorder audit){this.documents=documents;this.employees=employees;this.dispositions=dispositions;this.retention=retention;this.holds=holds;this.rbac=rbac;this.audit=audit;}
 @Transactional public EmployeeDocumentDisposition request(Long documentId,Authentication auth){EmployeeDocument d=document(documentId);require(auth,RbacPermission.PERSONAL_FILE_DISPOSITION_REQUEST,d);EmployeeDocumentRetentionApplication evidence=retention.evaluate(documentId,LocalDate.now());if(evidence.getEligibilityStatus()!=RetentionApplicationStatus.DISPOSITION_ELIGIBLE)throw new IllegalStateException("Document is not eligible for disposition");requireCurrentVerified(d);DocumentDispositionStatus status=holds.activeFor(d).isEmpty()?DocumentDispositionStatus.PENDING_APPROVAL:DocumentDispositionStatus.BLOCKED_BY_HOLD;EmployeeDocumentDisposition result=dispositions.save(new EmployeeDocumentDisposition(d,evidence,actor(auth),status));audit.record("EmployeeDocumentDisposition",result.getId(),AuditAction.CREATE,null,Map.of("status",status.name()));return result;}
 @Transactional public EmployeeDocumentDisposition approve(Long dispositionId,Authentication auth){EmployeeDocumentDisposition d=dispositions.findById(dispositionId).orElseThrow(()->new IllegalArgumentException("Disposition not found"));require(auth,RbacPermission.PERSONAL_FILE_PURGE_APPROVE,d.getDocument());revalidate(d);if(!holds.activeFor(d.getDocument()).isEmpty()){d.blockByHold();audit.record("EmployeeDocumentDisposition",d.getId(),AuditAction.UPDATE,null,Map.of("status",DocumentDispositionStatus.BLOCKED_BY_HOLD.name()));return d;}d.approve(actor(auth),Instant.now());audit.record("EmployeeDocumentDisposition",d.getId(),AuditAction.UPDATE,null,Map.of("status",DocumentDispositionStatus.APPROVED.name()));return d;}
 @Transactional public EmployeeDocumentDisposition reject(Long dispositionId,String reason,Authentication auth){EmployeeDocumentDisposition d=dispositions.findById(dispositionId).orElseThrow(()->new IllegalArgumentException("Disposition not found"));require(auth,RbacPermission.PERSONAL_FILE_PURGE_APPROVE,d.getDocument());d.reject(actor(auth),reason);audit.record("EmployeeDocumentDisposition",d.getId(),AuditAction.UPDATE,null,Map.of("status",DocumentDispositionStatus.REJECTED.name()));return d;}
 private void revalidate(EmployeeDocumentDisposition d){EmployeeDocumentRetentionApplication latest=retention.evaluate(d.getDocument().getId(),LocalDate.now());if(latest.getEligibilityStatus()!=RetentionApplicationStatus.DISPOSITION_ELIGIBLE)throw new IllegalStateException("Document is no longer eligible for disposition");requireCurrentVerified(d.getDocument());}
 private EmployeeDocument document(Long id){return documents.findById(id).orElseThrow(()->new IllegalArgumentException("Document not found"));} private Employee actor(Authentication a){Long id=in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(a);if(id==null)throw new org.springframework.security.access.AccessDeniedException("Authenticated employee is required");return employees.findById(id).orElseThrow(()->new org.springframework.security.access.AccessDeniedException("Authenticated employee is unavailable"));} private void require(Authentication a,String p,EmployeeDocument d){if(!rbac.hasPermissionInScope(a,p,d.getEmployee().getId()))throw new org.springframework.security.access.AccessDeniedException("Governance authority is not granted");} private void requireCurrentVerified(EmployeeDocument d){if(d.lifecycleState()!=DocumentLifecycleState.CURRENT_VERIFIED)throw new IllegalStateException("Only a current verified document can be dispositioned");}
}
