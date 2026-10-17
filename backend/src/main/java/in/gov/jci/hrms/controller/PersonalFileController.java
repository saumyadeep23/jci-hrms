package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PersonalFileDocumentResponse;
import in.gov.jci.hrms.dto.PersonalFileDecisionRequest;
import in.gov.jci.hrms.dto.PersonalFileVersionResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.security.*;
import in.gov.jci.hrms.service.PersonalFileService;
import in.gov.jci.hrms.service.PersonalFileVerificationService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * e-Personal File content endpoints. Configuration stays separate from content access. There is deliberately NO generic lifecycle-mutation endpoint: versions are
 * created only by initial upload / explicit replacement, and become current or superseded only through the Verify decision. Each endpoint re-authorises in the
 * service against actor + permission + personnel scope + type policy; the @PreAuthorize below is only the first gate.
 */
@RestController
@RequestMapping("/api/v1/employees/{employeeId}/personal-file")
public class PersonalFileController {
    private final PersonalFileService files; private final RbacSecurity rbac; private final PersonalFileVerificationService verification;
    public PersonalFileController(PersonalFileService files, RbacSecurity rbac, PersonalFileVerificationService verification) { this.files=files; this.rbac=rbac; this.verification=verification; }
    @GetMapping @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
    public List<PersonalFileDocumentResponse> list(@PathVariable Long employeeId, Authentication a) { return files.list(employeeId,a); }
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
    public ResponseEntity<PersonalFileDocumentResponse> upload(@PathVariable Long employeeId,@RequestParam String documentTypeCode,@RequestParam(required=false) String title,@RequestParam MultipartFile file,@RequestParam(required=false) LocalDate documentDate,@RequestParam(required=false) LocalDate effectiveDate,@RequestParam(required=false) LocalDate expiryDate,@RequestParam UUID privacyAcknowledgementId,Authentication a) { return ResponseEntity.status(201).body(files.upload(a,employeeId,documentTypeCode,title,file,documentDate,effectiveDate,expiryDate,privacyAcknowledgementId)); }
    /** Explicit replacement: the path names the logical document (any version of its chain); the chain id, version number and lifecycle flags are server-owned and cannot be supplied. */
    @PostMapping(path="/{documentId}/replacements",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
    public ResponseEntity<PersonalFileDocumentResponse> replace(@PathVariable Long employeeId,@PathVariable Long documentId,@RequestParam Long expectedVersion,@RequestParam(required=false) String title,@RequestParam MultipartFile file,@RequestParam(required=false) LocalDate documentDate,@RequestParam(required=false) LocalDate effectiveDate,@RequestParam(required=false) LocalDate expiryDate,@RequestParam UUID privacyAcknowledgementId,Authentication a) { return ResponseEntity.status(201).body(files.replace(a,employeeId,documentId,expectedVersion,title,file,documentDate,effectiveDate,expiryDate,privacyAcknowledgementId)); }
    @GetMapping("/{documentId}/versions") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
    public List<PersonalFileVersionResponse> versions(@PathVariable Long employeeId,@PathVariable Long documentId,Authentication a) { return files.history(employeeId,documentId,a); }
    @GetMapping("/{documentId}/preview") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
    public ResponseEntity<byte[]> preview(@PathVariable Long employeeId,@PathVariable Long documentId,Authentication a) { return body(files.readable(a,employeeId,documentId,DocumentAccessAction.PREVIEW),true); }
    @GetMapping("/{documentId}/download") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
    public ResponseEntity<byte[]> download(@PathVariable Long employeeId,@PathVariable Long documentId,Authentication a) { return body(files.readable(a,employeeId,documentId,DocumentAccessAction.DOWNLOAD),false); }
    @PostMapping("/{documentId}/verify") @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VERIFY', #employeeId)")
    public ResponseEntity<Void> verify(@PathVariable Long employeeId,@PathVariable Long documentId,@Valid @RequestBody PersonalFileDecisionRequest.Verify request,Authentication a) { verification.verifyDocument(documentId,request.expectedVersion(),request.remarks(),a); return ResponseEntity.noContent().build(); }
    @PostMapping("/{documentId}/reject") @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VERIFY', #employeeId)")
    public ResponseEntity<Void> reject(@PathVariable Long employeeId,@PathVariable Long documentId,@Valid @RequestBody PersonalFileDecisionRequest.Reject request,Authentication a) { verification.rejectDocument(documentId,request.expectedVersion(),request.reason(),a); return ResponseEntity.noContent().build(); }
    private ResponseEntity<byte[]> body(EmployeeDocument d,boolean inline){ String safe=(d.getOriginalFilename()==null?d.getDocumentTitle():d.getOriginalFilename()).replace("\"","");return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.getMimeType())).header(HttpHeaders.CONTENT_DISPOSITION,(inline?"inline":"attachment")+"; filename=\""+safe+"\"").body(files.content(d)); }
}
