package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.dto.PersonalFileCapabilities;
import in.gov.jci.hrms.dto.PersonalFileDocumentResponse;
import in.gov.jci.hrms.dto.PersonalFileVersionResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.CurrentEmployeeResolver;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Governed Phase 2C document lifecycle. Missing type or visibility policy always denies access.
 * P2: explicit replacement (new version) upload, authorised version history and the server-authoritative capability model. Capabilities are UX hints only - every
 * operation below (and every controller endpoint) re-authorises independently.
 */
@Service
@Transactional(readOnly = true)
public class PersonalFileService {
    private final EmployeeRepository employees; private final EmployeeDocumentRepository documents;
    private final DocumentTypeRepository types; private final DocumentVisibilityRuleRepository rules;
    private final DocumentStorageService storage; private final RbacSecurity rbac; private final AuditLogRecorder audit; private final CurrentEmployeeResolver currentEmployee; private final PersonalFileSecurityAdmissionService admission; private final PersonalFilePrivacyNoticeService privacy; private final PersonalFileSecurityIntakeService intakes; private final EmployeeDocumentDispositionRepository dispositions;
    @Autowired
    public PersonalFileService(EmployeeRepository employees, EmployeeDocumentRepository documents, DocumentTypeRepository types,
            DocumentVisibilityRuleRepository rules, DocumentStorageService storage, RbacSecurity rbac, AuditLogRecorder audit, CurrentEmployeeResolver currentEmployee, PersonalFileSecurityAdmissionService admission, PersonalFilePrivacyNoticeService privacy, PersonalFileSecurityIntakeService intakes, EmployeeDocumentDispositionRepository dispositions) {
        this.employees=employees; this.documents=documents; this.types=types; this.rules=rules; this.storage=storage; this.rbac=rbac; this.audit=audit; this.currentEmployee=currentEmployee; this.admission=admission; this.privacy=privacy; this.intakes=intakes; this.dispositions=dispositions;
    }

    /** Validated, fingerprinted upload payload shared by initial upload and replacement (one ingestion path). */
    private record Ingested(byte[] bytes, String mime, String name, String digest, long size, UUID correlationId, SecurityAdmissionResult admission) { }

    /** INITIAL upload: creates a brand-new logical chain at version 1. The chain id and version number are never client input. */
    /** @deprecated Deliberately fails closed; HTTP clients must first obtain a privacy acknowledgement. */
    @Deprecated
    public PersonalFileDocumentResponse upload(Authentication a, Long employeeId, String typeCode, String title, MultipartFile file,
            LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate) {
        return upload(a, employeeId, typeCode, title, file, documentDate, effectiveDate, expiryDate, null);
    }
    @Transactional
    public PersonalFileDocumentResponse upload(Authentication a, Long employeeId, String typeCode, String title, MultipartFile file,
            LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate, UUID privacyAcknowledgementId) {
        DocumentType type=types.findByCodeIgnoreCaseAndActiveTrue(typeCode).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_TYPE_NOT_FOUND_OR_INACTIVE"));
        Employee subject=employees.findById(employeeId).orElseThrow(()->new BusinessRuleViolationException("EMPLOYEE_NOT_FOUND"));
        Employee uploader=uploaderOf(a);
        privacy.requireAndConsume(a,employeeId,privacyAcknowledgementId,SecurityAdmissionSource.INITIAL);
        Ingested in=ingest(type,file,documentDate,effectiveDate,expiryDate,uploader.getId(),employeeId,SecurityAdmissionSource.INITIAL,privacyAcknowledgementId,null);
        String key=newKey(employeeId,in.name());
        try { storage.store(key,in.bytes()); } catch(IOException e){ throw new BusinessRuleViolationException("PERSONAL_FILE_STORE_FAILED"); }
        EmployeeDocument doc=new EmployeeDocument(subject, DocumentCategory.OTHER, title==null||title.isBlank()?type.getDisplayName():title, key);
        doc.setMimeType(in.mime()); doc.setFileSizeBytes(in.size()); doc.govern(type,in.name(),in.digest(),type.getDefaultConfidentiality(),documentDate,effectiveDate,expiryDate);
        doc.beginLogicalDocument(UUID.randomUUID(), 1, false); doc.recordUploader(uploader);
        EmployeeDocument saved=documents.save(doc);
        intakes.recordAdmission(in.correlationId(),uploader.getId(),employeeId,null,type.getId(),SecurityAdmissionSource.INITIAL,saved.getId(),in.admission());
        return response(saved, new PersonalFileCapabilities(true,false,false,false,false,false,false), false);
    }

    /**
     * REPLACEMENT: appends the next server-allocated version to the logical chain of {@code sourceDocumentId}. The new version is PENDING and NOT current; the existing
     * current version stays authoritative until an authorised verifier verifies the replacement (see PersonalFileVerificationService). Nothing about the source version
     * (binary, storage key, DEK, fingerprint) is touched - the replacement is ingested and stored as a new object.
     */
    /** @deprecated Deliberately fails closed; HTTP clients must first obtain a privacy acknowledgement. */
    @Deprecated
    public PersonalFileDocumentResponse replace(Authentication a, Long employeeId, Long sourceDocumentId, Long expectedVersion, String title, MultipartFile file,
            LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate) {
        return replace(a, employeeId, sourceDocumentId, expectedVersion, title, file, documentDate, effectiveDate, expiryDate, null);
    }
    @Transactional
    public PersonalFileDocumentResponse replace(Authentication a, Long employeeId, Long sourceDocumentId, Long expectedVersion, String title, MultipartFile file,
            LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate, UUID privacyAcknowledgementId) {
        Long me=currentEmployee.currentEmployeeId(a);
        DocumentActorClass actor=actorClass(employeeId,a,me,RbacPermission.PERSONAL_FILE_UPLOAD);   // authorise the path subject BEFORE looking anything up
        EmployeeDocument source=documents.findById(sourceDocumentId).filter(x->x.getEmployee().getId().equals(employeeId)).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_NOT_FOUND"));
        if(source.getDocumentType()==null||source.getLogicalDocumentId()==null) throw new BusinessRuleViolationException("PERSONAL_FILE_REPLACEMENT_NOT_APPLICABLE");
        if(!allowed(source,actor,DocumentAccessAction.METADATA_VIEW)) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED");
        DocumentType type=source.getDocumentType();
        if(!type.isActive()||!type.isVersioningAllowed()) throw new BusinessRuleViolationException("PERSONAL_FILE_REPLACEMENT_NOT_ALLOWED_FOR_TYPE");
        documents.lockChain(source.getLogicalDocumentId());          // serialises concurrent replacements / decisions of this logical document
        List<EmployeeDocument> chain=documents.findByLogicalDocumentIdOrderByVersionNumberAsc(source.getLogicalDocumentId());   // fresh read AFTER the lock: sees versions committed while we waited
        if(chain.stream().anyMatch(x->!x.getEmployee().getId().equals(employeeId))) throw new BusinessRuleViolationException("PERSONAL_FILE_CHAIN_INVALID");
        if(expectedVersion==null||!expectedVersion.equals(source.getVersion())) throw new ConcurrencyConflictException("PERSONAL_FILE_STALE_REPLACEMENT");
        EmployeeDocument head=chain.stream().max(Comparator.comparing(EmployeeDocument::getVersionNumber)).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_CHAIN_INVALID"));
        if(chain.stream().anyMatch(x->x.getVerificationStatus()==DocumentVerificationStatus.PENDING)) throw new ConcurrencyConflictException("PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS");   // BCR_PENDING: MULTIPLE_PENDING_REPLACEMENT_POLICY
        if(!head.getId().equals(source.getId())) throw new ConcurrencyConflictException("PERSONAL_FILE_REPLACEMENT_SOURCE_NOT_LATEST");
        DocumentLifecycleState state=head.lifecycleState();
        if(state!=DocumentLifecycleState.CURRENT_VERIFIED&&state!=DocumentLifecycleState.REJECTED) throw new BusinessRuleViolationException("PERSONAL_FILE_REPLACEMENT_NOT_ELIGIBLE");
        privacy.requireAndConsume(a,employeeId,privacyAcknowledgementId,SecurityAdmissionSource.REPLACEMENT);
        Ingested in=ingest(type,file,documentDate,effectiveDate,expiryDate,me,employeeId,SecurityAdmissionSource.REPLACEMENT,privacyAcknowledgementId,source.getId());
        String key=newKey(employeeId,in.name());
        EmployeeDocument doc=new EmployeeDocument(source.getEmployee(), DocumentCategory.OTHER, title==null||title.isBlank()?source.getDocumentTitle():title, key);
        doc.setMimeType(in.mime()); doc.setFileSizeBytes(in.size()); doc.govern(type,in.name(),in.digest(),source.getConfidentiality(),documentDate,effectiveDate,expiryDate);
        doc.beginLogicalDocument(source.getLogicalDocumentId(), head.getVersionNumber()+1, false);
        doc.recordUploader(employees.findById(me).orElseThrow(()->new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED")));
        EmployeeDocument saved; try { saved=documents.saveAndFlush(doc); } catch(org.springframework.dao.DataIntegrityViolationException e) { throw new ConcurrencyConflictException("PERSONAL_FILE_REPLACEMENT_CONFLICT"); }                                           // DB unique indexes (chain+version, one pending) are enforced here, before any binary is written
        try { storage.store(key,in.bytes()); } catch(IOException e){ throw new BusinessRuleViolationException("PERSONAL_FILE_STORE_FAILED"); }   // rolls the version back: no orphaned logical version
        intakes.recordAdmission(in.correlationId(),me,employeeId,source.getId(),type.getId(),SecurityAdmissionSource.REPLACEMENT,saved.getId(),in.admission());
        Map<String,Object> after=new LinkedHashMap<>();
        after.put("action","DOCUMENT_REPLACEMENT_UPLOAD"); after.put("actorEmployeeId",me); after.put("subjectEmployeeId",employeeId); after.put("logicalDocumentId",saved.getLogicalDocumentId().toString());
        after.put("versionNumber",saved.getVersionNumber()); after.put("replacesDocumentId",source.getId()); after.put("status",saved.getVerificationStatus().name());
        audit.record("EmployeeDocument",saved.getId(),AuditAction.CREATE,null,after);
        return response(saved, capabilities(saved,actor,a,me,List.of(head,saved)), true);
    }

    public List<PersonalFileDocumentResponse> list(Long employeeId, Authentication a) {
        Long me=currentEmployee.currentEmployeeId(a);
        DocumentActorClass actor=actorClass(employeeId,a,me,RbacPermission.PERSONAL_FILE_VIEW);
        List<EmployeeDocument> all=documents.findByEmployeeIdAndDocumentTypeIsNotNullOrderByUploadedAtDesc(employeeId);
        Map<UUID,List<EmployeeDocument>> chains=all.stream().filter(d->d.getLogicalDocumentId()!=null).collect(Collectors.groupingBy(EmployeeDocument::getLogicalDocumentId));
        return all.stream().filter(d->allowed(d,actor,DocumentAccessAction.METADATA_VIEW)).map(d->{
            List<EmployeeDocument> chain=d.getLogicalDocumentId()==null?List.of(d):chains.get(d.getLogicalDocumentId());
            return response(d, capabilities(d,actor,a,me,chain), chain.stream().anyMatch(x->x.getVerificationStatus()==DocumentVerificationStatus.PENDING&&x.getVersionNumber()!=null&&x.getVersionNumber()>1));
        }).toList();
    }

    /** Authorised version history of the logical document containing {@code documentId}: every version, version number DESC. */
    public List<PersonalFileVersionResponse> history(Long employeeId, Long documentId, Authentication a) {
        Long me=currentEmployee.currentEmployeeId(a);
        DocumentActorClass actor=actorClass(employeeId,a,me,RbacPermission.PERSONAL_FILE_VIEW);
        EmployeeDocument anchor=documents.findById(documentId).filter(x->x.getEmployee().getId().equals(employeeId)).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_NOT_FOUND"));
        if(anchor.getDocumentType()==null||anchor.getLogicalDocumentId()==null) throw new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_NOT_FOUND");
        if(!allowed(anchor,actor,DocumentAccessAction.METADATA_VIEW)) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED");
        List<EmployeeDocument> chain=documents.findByLogicalDocumentIdOrderByVersionNumberDesc(anchor.getLogicalDocumentId());
        if(chain.stream().anyMatch(x->!x.getEmployee().getId().equals(employeeId))) throw new BusinessRuleViolationException("PERSONAL_FILE_CHAIN_INVALID");
        boolean hr=actor==DocumentActorClass.HR_IN_SCOPE;
        List<PersonalFileVersionResponse> out=new ArrayList<>();
        for(EmployeeDocument d:chain){
            if(!allowed(d,actor,DocumentAccessAction.METADATA_VIEW)) continue;
            PersonalFileCapabilities c=capabilities(d,actor,a,me,chain);
            boolean decided=d.getVerificationStatus()!=DocumentVerificationStatus.PENDING;
            out.add(new PersonalFileVersionResponse(d.getId(),d.getLogicalDocumentId().toString(),d.getVersionNumber(),d.getDocumentType().getCode(),d.getDocumentType().getDisplayName(),
                d.getDocumentTitle(),d.getOriginalFilename(),d.getMimeType(),d.getFileSizeBytes(),d.getConfidentiality().name(),d.getDocumentDate(),d.getEffectiveDate(),d.getExpiryDate(),
                d.getUploadedAt(),hr&&d.getUploadedBy()!=null?d.getUploadedBy().getEmployeeCode():null,d.getVerificationStatus().name(),d.lifecycleState().name(),d.isCurrentVersion(),d.getSupersededAt(),
                hr&&decided&&d.getVerificationActor()!=null?d.getVerificationActor().getEmployeeCode():null,decided?d.getVerificationDecidedAt():null,hr&&decided?d.getVerificationRemarks():null,
                hr?d.getSha256():null,d.getVersion(),c));
        }
        return out;
    }

    /** Preview/download of ANY version (current or historical): each access re-applies authentication, permission+scope, type policy and content-access rules for that version. */
    public EmployeeDocument readable(Authentication a, Long employeeId, Long documentId, DocumentAccessAction action) {
        Long me=currentEmployee.currentEmployeeId(a);
        DocumentActorClass actor=actorClass(employeeId,a,me,RbacPermission.PERSONAL_FILE_VIEW);
        EmployeeDocument d=documents.findById(documentId).filter(x->x.getEmployee().getId().equals(employeeId)).orElseThrow(()->new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_NOT_FOUND"));
        if (isApplicationObjectPurged(d)) throw new BusinessRuleViolationException("PERSONAL_FILE_CONTENT_PURGED");
        if(!allowed(d,actor,action)) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED");
        return d;
    }
    public byte[] content(EmployeeDocument document) { if(isApplicationObjectPurged(document)) throw new BusinessRuleViolationException("PERSONAL_FILE_CONTENT_PURGED"); try{return storage.read(document.getFileS3Key());}catch(IOException e){throw new BusinessRuleViolationException("PERSONAL_FILE_CONTENT_UNAVAILABLE");} }
    private boolean isApplicationObjectPurged(EmployeeDocument document) { return document.getId()!=null && dispositions.existsByDocumentIdAndStatus(document.getId(), DocumentDispositionStatus.EXECUTED); }

    /** SELF (the subject) or HR in scope holding {@code permission}; anything else - including SYSTEM_ADMIN without the business grant - is denied. */
    private DocumentActorClass actorClass(Long subjectId, Authentication a, Long me, String permission) {
        if(me==null||subjectId==null) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED");
        if(me.equals(subjectId)) return DocumentActorClass.SELF;
        if(rbac.hasPermissionInScope(a,permission,subjectId)) return DocumentActorClass.HR_IN_SCOPE;
        throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED");
    }
    private Employee uploaderOf(Authentication a) { Long me=currentEmployee.currentEmployeeId(a); if(me==null) throw new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED"); return employees.findById(me).orElseThrow(()->new AccessDeniedException("PERSONAL_FILE_ACCESS_DENIED")); }
    private boolean allowed(EmployeeDocument d,DocumentActorClass actor,DocumentAccessAction action) { if(d.getDocumentType()==null)return false; return rules.findByDocumentTypeIdAndActorClass(d.getDocumentType().getId(),actor).map(r->switch(action){case METADATA_VIEW->r.isMetadataView();case PREVIEW->r.isPreview();case DOWNLOAD->r.isDownload();}).orElse(false); }

    /**
     * Server-authoritative capabilities for one version. Each flag is independent (metadata never implies preview, preview never implies download); unresolved inputs fail closed.
     * {@code chain} must contain every version of the logical document (or the document alone when it has no chain).
     */
    private PersonalFileCapabilities capabilities(EmployeeDocument d, DocumentActorClass actor, Authentication a, Long me, List<EmployeeDocument> chain) {
        boolean metadata=allowed(d,actor,DocumentAccessAction.METADATA_VIEW);
        boolean preview=allowed(d,actor,DocumentAccessAction.PREVIEW);
        boolean download=allowed(d,actor,DocumentAccessAction.DOWNLOAD);
        Long subjectId=d.getEmployee().getId();
        boolean decisionEligible=d.getVerificationStatus()==DocumentVerificationStatus.PENDING&&me!=null&&!me.equals(subjectId)&&rbac.hasPermissionInScope(a,RbacPermission.PERSONAL_FILE_VERIFY,subjectId);
        return new PersonalFileCapabilities(metadata,preview,download,decisionEligible,decisionEligible,canReplace(d,actor,a,me,chain,metadata),metadata);
    }
    private boolean canReplace(EmployeeDocument d, DocumentActorClass actor, Authentication a, Long me, List<EmployeeDocument> chain, boolean metadata) {
        DocumentType type=d.getDocumentType();
        if(!metadata||me==null||type==null||!type.isActive()||!type.isVersioningAllowed()||d.getLogicalDocumentId()==null||chain==null||chain.isEmpty()) return false;
        boolean authority=actor==DocumentActorClass.SELF||(actor==DocumentActorClass.HR_IN_SCOPE&&rbac.hasPermissionInScope(a,RbacPermission.PERSONAL_FILE_UPLOAD,d.getEmployee().getId()));
        if(!authority) return false;
        if(chain.stream().anyMatch(x->x.getVerificationStatus()==DocumentVerificationStatus.PENDING)) return false;
        EmployeeDocument head=chain.stream().filter(x->x.getVersionNumber()!=null).max(Comparator.comparing(EmployeeDocument::getVersionNumber)).orElse(null);
        if(head==null||!head.getId().equals(d.getId())) return false;
        DocumentLifecycleState state=head.lifecycleState();
        return state==DocumentLifecycleState.CURRENT_VERIFIED||state==DocumentLifecycleState.REJECTED;
    }

    private Ingested ingest(DocumentType type, MultipartFile file, LocalDate documentDate, LocalDate effectiveDate, LocalDate expiryDate, Long actorId, Long subjectId, SecurityAdmissionSource source, UUID privacyAcknowledgementId, Long sourceDocumentId) {
        if(file==null||file.isEmpty()) throw new BusinessRuleViolationException("PERSONAL_FILE_FILE_REQUIRED");
        if(type.isDocumentDateRequired()&&documentDate==null) throw new BusinessRuleViolationException("PERSONAL_FILE_DOCUMENT_DATE_REQUIRED");
        if(type.isEffectiveDateRequired()&&effectiveDate==null) throw new BusinessRuleViolationException("PERSONAL_FILE_EFFECTIVE_DATE_REQUIRED");
        if(!type.isExpiryDateApplicable()&&expiryDate!=null) throw new BusinessRuleViolationException("PERSONAL_FILE_EXPIRY_DATE_NOT_APPLICABLE");
        String mime=file.getContentType();
        if(mime==null || type.getAllowedMimeTypes()==null || !List.of(type.getAllowedMimeTypes().split(",")).stream().map(String::trim).anyMatch(mime::equals)) throw new BusinessRuleViolationException("PERSONAL_FILE_MIME_TYPE_NOT_ALLOWED");
        if(type.getMaxFileSizeBytes()==null||file.getSize()>type.getMaxFileSizeBytes()) throw new BusinessRuleViolationException("PERSONAL_FILE_FILE_SIZE_NOT_ALLOWED");
        byte[] bytes; try { bytes=file.getBytes(); } catch(IOException e){ throw new BusinessRuleViolationException("PERSONAL_FILE_READ_FAILED"); }
        if(!FileSignatureValidator.matchesDeclaredType(bytes,mime)) throw new BusinessRuleViolationException("PERSONAL_FILE_SIGNATURE_MISMATCH");
        String name=file.getOriginalFilename()==null?"file":file.getOriginalFilename().replaceAll(".*[\\\\/]", "").replaceAll("[^A-Za-z0-9._-]", "_");
        SecurityAdmissionResult admitted=admission.admit(new SecurityAdmissionRequest(actorId,subjectId,type,source,privacyAcknowledgementId,bytes,mime,name));
        if(!admitted.admitted()) { intakes.recordRefusal(privacyAcknowledgementId,actorId,subjectId,sourceDocumentId,type.getId(),source,admitted); throw new BusinessRuleViolationException("PERSONAL_FILE_SECURITY_"+admitted.outcome().name()); }
        byte[] secured=admitted.admittedContent();
        if(!FileSignatureValidator.matchesDeclaredType(secured,mime)) throw new BusinessRuleViolationException("PERSONAL_FILE_SECURITY_TRANSFORM_INVALID");
        return new Ingested(secured,mime,name,sha256(secured),secured.length,privacyAcknowledgementId,admitted);
    }
    private String newKey(Long employeeId, String name) { return "personal-file/"+employeeId+"/"+UUID.randomUUID()+"_"+name; }
    private PersonalFileDocumentResponse response(EmployeeDocument d, PersonalFileCapabilities c, boolean replacementPending){return new PersonalFileDocumentResponse(d.getId(),d.getDocumentType().getCode(),d.getDocumentType().getDisplayName(),d.getDocumentTitle(),d.getOriginalFilename(),d.getMimeType(),d.getFileSizeBytes(),d.getSha256(),d.getConfidentiality().name(),d.getDocumentDate(),d.getEffectiveDate(),d.getExpiryDate(),d.getUploadedAt(),d.isVerified(),d.getVerificationStatus().name(),d.getVersion(),d.getLogicalDocumentId()==null?null:d.getLogicalDocumentId().toString(),d.getVersionNumber(),d.isCurrentVersion(),d.getSupersededAt(),d.lifecycleState().name(),replacementPending,c);}
    private String sha256(byte[] data){try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
