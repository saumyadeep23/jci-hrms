package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import jakarta.transaction.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Server-side hold lifecycle. Client input never decides the employee/document relationship. */
@Service
public class PersonalFileHoldService {
 private final EmployeeDocumentHoldRepository holds; private final EmployeeDocumentRepository documents; private final EmployeeRepository employees; private final DocumentTypeRepository types; private final RbacSecurity rbac; private final AuditLogRecorder audit;
 public PersonalFileHoldService(EmployeeDocumentHoldRepository holds, EmployeeDocumentRepository documents, EmployeeRepository employees, DocumentTypeRepository types, RbacSecurity rbac, AuditLogRecorder audit){this.holds=holds;this.documents=documents;this.employees=employees;this.types=types;this.rbac=rbac;this.audit=audit;}
 @Transactional public EmployeeDocumentHold placeForDocument(Long documentId,String basis,String reason,Instant expiresAt,Authentication auth){ EmployeeDocument d=documents.findById(documentId).orElseThrow(()->new IllegalArgumentException("Document not found")); Employee actor=actor(auth); requireScoped(auth,d.getEmployee().getId()); EmployeeDocumentHold h=holds.save(EmployeeDocumentHold.forDocument(d,actor,basis,reason,expiresAt)); audit.record("EmployeeDocumentHold",h.getId(),AuditAction.CREATE,null,Map.of("targetKind","DOCUMENT","status","ACTIVE"));return h; }
 @Transactional public EmployeeDocumentHold placeForEmployee(Long employeeId,String basis,String reason,Instant expiresAt,Authentication auth){ Employee target=employees.findById(employeeId).orElseThrow(()->new IllegalArgumentException("Employee not found")); Employee actor=actor(auth); requireScoped(auth,target.getId()); EmployeeDocumentHold h=holds.save(EmployeeDocumentHold.forEmployee(target,actor,basis,reason,expiresAt)); audit.record("EmployeeDocumentHold",h.getId(),AuditAction.CREATE,null,Map.of("targetKind","EMPLOYEE","status","ACTIVE"));return h; }
 /** Type-wide holds require ALL_JCI because V138 has no narrower employee target to scope-check. */
 @Transactional public EmployeeDocumentHold placeForDocumentType(Long typeId,String basis,String reason,Instant expiresAt,Authentication auth){ if(!rbac.hasPermissionAllJci(auth,RbacPermission.PERSONAL_FILE_HOLD_ADMIN)) throw new org.springframework.security.access.AccessDeniedException("Hold authority is not granted"); Employee actor=actor(auth); DocumentType type=types.findById(typeId).orElseThrow(()->new IllegalArgumentException("Document type not found")); EmployeeDocumentHold h=holds.save(EmployeeDocumentHold.forDocumentType(type,actor,basis,reason,expiresAt));audit.record("EmployeeDocumentHold",h.getId(),AuditAction.CREATE,null,Map.of("targetKind","DOCUMENT_TYPE","status","ACTIVE"));return h; }
 @Transactional public EmployeeDocumentHold release(Long holdId,String reason,Authentication auth){ EmployeeDocumentHold h=holds.findById(holdId).orElseThrow(()->new IllegalArgumentException("Hold not found")); Long scopeEmployee=targetEmployeeId(h); if(scopeEmployee==null ? !rbac.hasPermissionAllJci(auth,RbacPermission.PERSONAL_FILE_HOLD_ADMIN) : !rbac.hasPermissionInScope(auth,RbacPermission.PERSONAL_FILE_HOLD_ADMIN,scopeEmployee)) throw new org.springframework.security.access.AccessDeniedException("Hold authority is not granted"); h.release(actor(auth),reason,Instant.now()); audit.record("EmployeeDocumentHold",h.getId(),AuditAction.UPDATE,Map.of("status","ACTIVE"),Map.of("status","RELEASED"));return h; }
 @Transactional public List<EmployeeDocumentHold> activeFor(EmployeeDocument d){ Instant now=Instant.now(); List<EmployeeDocumentHold> result=new ArrayList<>();result.addAll(holds.findByTargetDocumentIdAndStatusAndExpiresAtAfter(d.getId(),DocumentHoldStatus.ACTIVE,now));result.addAll(holds.findByTargetEmployeeIdAndStatusAndExpiresAtAfter(d.getEmployee().getId(),DocumentHoldStatus.ACTIVE,now));if(d.getDocumentType()!=null)result.addAll(holds.findByTargetDocumentTypeIdAndStatusAndExpiresAtAfter(d.getDocumentType().getId(),DocumentHoldStatus.ACTIVE,now));return result; }
 private Employee actor(Authentication auth){ Long id=in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(auth);if(id==null)throw new org.springframework.security.access.AccessDeniedException("Authenticated employee is required");return employees.findById(id).orElseThrow(()->new org.springframework.security.access.AccessDeniedException("Authenticated employee is unavailable")); }
 private void requireScoped(Authentication auth,Long employeeId){if(!rbac.hasPermissionInScope(auth,RbacPermission.PERSONAL_FILE_HOLD_ADMIN,employeeId))throw new org.springframework.security.access.AccessDeniedException("Hold authority is not granted");}
 private Long targetEmployeeId(EmployeeDocumentHold h){return h.getTargetKind()==DocumentHoldTargetKind.DOCUMENT?h.getTargetDocument().getEmployee().getId():h.getTargetKind()==DocumentHoldTargetKind.EMPLOYEE?h.getTargetEmployee().getId():null;}
}
