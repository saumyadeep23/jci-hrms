package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.MedicalClaimDocumentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * MED-2: employee-portal evidence documents for a {@code MedicalClaim}. Ownership-scoped via the
 * same {@code MEDICAL_CLAIM_SUBMIT} permission as {@code MedicalClaimPortalController} - no new
 * RBAC permission for this sub-resource, mirroring {@code TravelClaimDocumentController}.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/portal/employee/{employeeCode}/claims/{id}/documents")
public class MedicalClaimDocumentController {

    private final MedicalClaimDocumentService documentService;

    public MedicalClaimDocumentController(MedicalClaimDocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public List<MedicalClaimDocumentResponse> list(@PathVariable String employeeCode, @PathVariable Long id) {
        return documentService.list(id, employeeCode);
    }

    @PostMapping(consumes = "multipart/form-data")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<MedicalClaimDocumentResponse> upload(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam("documentType") String documentType,
            @RequestParam(value = "pageStart", required = false) Integer pageStart,
            @RequestParam(value = "pageEnd", required = false) Integer pageEnd) {
        return ResponseEntity.ok(documentService.upload(id, employeeCode, documentType, pageStart, pageEnd, file));
    }

    @PostMapping("/{documentId}/identify")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public MedicalClaimDocumentResponse identify(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long documentId,
            @Valid @RequestBody MedicalClaimDocumentIdentifyRequest request) {
        return documentService.identify(id, documentId, employeeCode, request);
    }

    @GetMapping("/{documentId}/download")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<byte[]> download(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long documentId) {
        MedicalClaimDocumentResponse meta = documentService.metadata(id, documentId, employeeCode);
        byte[] content = documentService.download(id, documentId, employeeCode);
        String mimeType = meta.mimeType() != null ? meta.mimeType() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + sanitize(meta.originalFilename()) + "\"")
                .contentType(MediaType.parseMediaType(mimeType))
                .body(content);
    }

    @DeleteMapping("/{documentId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<Void> remove(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long documentId) {
        documentService.remove(id, documentId, employeeCode);
        return ResponseEntity.noContent().build();
    }

    private String sanitize(String filename) {
        return filename == null ? "document" : filename.replaceAll("[\"\\r\\n]", "_");
    }
}
