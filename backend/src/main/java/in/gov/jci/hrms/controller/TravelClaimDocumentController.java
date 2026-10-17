package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimDocumentResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.TravelClaimDocumentService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * TA3: employee-portal evidence documents for a {@code TravelClaim}. Ownership-scoped via the same
 * {@code TRAVEL_CLAIM_SUBMIT} permission as {@code TravelClaimController} (journey legs/overnight
 * stays reuse it the same way) - no new RBAC permission was introduced for this sub-resource.
 */
@RestController
@RequestMapping("/api/v1/travel-claims/portal/employee/{employeeCode}/claims/{id}/documents")
public class TravelClaimDocumentController {

    private final TravelClaimDocumentService documentService;

    public TravelClaimDocumentController(TravelClaimDocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimDocumentResponse>> list(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(documentService.list(id, employeeCode));
    }

    @PostMapping(consumes = "multipart/form-data")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimDocumentResponse> upload(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam("category") String category,
            @RequestParam(value = "legId", required = false) Long legId,
            @RequestParam(value = "stayId", required = false) Long stayId,
            Authentication auth) {
        return ResponseEntity.ok(documentService.upload(id, employeeCode, category, legId, stayId, file));
    }

    @GetMapping("/{documentId}/download")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<byte[]> download(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long documentId, Authentication auth) {
        TravelClaimDocumentResponse meta = documentService.metadata(id, documentId, employeeCode);
        byte[] content = documentService.download(id, documentId, employeeCode);
        String mimeType = meta.mimeType() != null ? meta.mimeType() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + sanitize(meta.originalFilename()) + "\"")
                .contentType(MediaType.parseMediaType(mimeType))
                .body(content);
    }

    @DeleteMapping("/{documentId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<Void> remove(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long documentId, Authentication auth) {
        documentService.remove(id, documentId, employeeCode);
        return ResponseEntity.noContent().build();
    }

    private String sanitize(String filename) {
        return filename == null ? "document" : filename.replaceAll("[\"\\r\\n]", "_");
    }
}
