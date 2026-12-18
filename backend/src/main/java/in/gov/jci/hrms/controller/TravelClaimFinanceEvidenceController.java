package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimDocumentResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.DocumentStorageService;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

/** Read-only, claim-scoped evidence preview. No employee impersonation and no attachment download response. */
@RestController
@RequestMapping("/api/v1/travel-claims/finance/{claimId}/documents")
@PreAuthorize("@rbac.hasPermission(authentication, 'TRAVEL_CLAIM_FINANCE_VIEW')")
public class TravelClaimFinanceEvidenceController {
    private final TravelClaimRepository claims;
    private final TravelClaimDocumentRepository documents;
    private final DocumentStorageService storage;
    public TravelClaimFinanceEvidenceController(TravelClaimRepository claims, TravelClaimDocumentRepository documents, DocumentStorageService storage) {
        this.claims=claims;this.documents=documents;this.storage=storage;
    }
    private void requireVisible(Long claimId) {
        var claim=claims.findById(claimId).orElseThrow(() -> new BusinessRuleViolationException("Bill not found"));
        if(!Set.of(TravelClaimStatus.HR_APPROVED,TravelClaimStatus.FINANCIALLY_APPROVED).contains(claim.getStatus()))
            throw new BusinessRuleViolationException("Bill has not been forwarded to Finance");
    }
    @GetMapping
    @Transactional(readOnly=true)
    public List<TravelClaimDocumentResponse> list(@PathVariable Long claimId) {
        requireVisible(claimId);
        return documents.findByClaim_IdOrderByUploadedAtAsc(claimId).stream().map(TravelClaimDocumentResponse::from).toList();
    }
    @GetMapping("/{documentId}/view")
    @Transactional(readOnly=true)
    public ResponseEntity<byte[]> view(@PathVariable Long claimId,@PathVariable Long documentId) {
        requireVisible(claimId);
        var doc=documents.findByIdAndClaim_Id(documentId,claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Supporting document does not belong to this bill"));
        String mime=doc.getEmployeeDocument().getMimeType();
        if(mime==null || !Set.of("application/pdf","image/png","image/jpeg","image/webp","image/gif").contains(mime.toLowerCase(Locale.ROOT)))
            throw new BusinessRuleViolationException("This document cannot be previewed inline; PDF and image evidence are supported");
        try {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime))
                    .header(HttpHeaders.CONTENT_DISPOSITION,"inline")
                    .header("X-Content-Type-Options","nosniff")
                    .cacheControl(CacheControl.noStore())
                    .body(storage.read(doc.getEmployeeDocument().getFileS3Key()));
        } catch(IOException ex) {throw new UncheckedIOException("Could not open the supporting evidence",ex);}
    }
}
