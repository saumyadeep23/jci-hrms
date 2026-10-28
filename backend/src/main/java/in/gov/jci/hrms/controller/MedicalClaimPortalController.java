package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.dto.MedicalClaimSubmissionResponse;
import in.gov.jci.hrms.dto.MedicalClaimTreatmentEpisodeRequest;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalClaimBillLineService;
import in.gov.jci.hrms.service.MedicalClaimDraftGenerationService;
import in.gov.jci.hrms.service.MedicalClaimPortalService;
import in.gov.jci.hrms.service.MedicalClaimPrintService;
import in.gov.jci.hrms.service.MedicalClaimSubmissionService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * MED-2: Medical Bill Workspace employee portal - create a claim shell and list/view only the
 * caller's own claims. Ownership-scoped via {@code MEDICAL_CLAIM_SUBMIT} (SELF scope), the same
 * {@code @rbac.hasPermissionInScopeByEmployeeCode} pattern as the TA/DA employee portal. This is
 * the fix for the ownership-scoping defect described in the pre-existing, still-disabled
 * {@code MedicalClaimController}'s Javadoc - see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/portal/employee/{employeeCode}/claims")
public class MedicalClaimPortalController {

    private final MedicalClaimPortalService service;
    private final MedicalClaimBillLineService billLineService;
    private final MedicalClaimSubmissionService submissionService;
    private final MedicalClaimPrintService printService;
    private final MedicalClaimDraftGenerationService draftGenerationService;

    public MedicalClaimPortalController(MedicalClaimPortalService service, MedicalClaimBillLineService billLineService,
                                         MedicalClaimSubmissionService submissionService, MedicalClaimPrintService printService,
                                         MedicalClaimDraftGenerationService draftGenerationService) {
        this.service = service;
        this.billLineService = billLineService;
        this.submissionService = submissionService;
        this.printService = printService;
        this.draftGenerationService = draftGenerationService;
    }

    /** MED-12A: explicit manual-fallback action - records honest manual provenance, never a fabricated generation. */
    @PostMapping("/{id}/prepare-manually")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<Void> prepareManually(@PathVariable String employeeCode, @PathVariable Long id) {
        draftGenerationService.prepareManually(id, employeeCode);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public List<MedicalClaimResponse> listOwn(@PathVariable String employeeCode) {
        return service.listOwn(employeeCode);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimResponse getOwn(@PathVariable String employeeCode, @PathVariable Long id) {
        List<MedicalClaimBillLineResponse> billLines = billLineService.list(id, employeeCode);
        return service.getOwn(id, employeeCode).withBillLines(billLines);
    }

    @PostMapping
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<MedicalClaimResponse> createDraft(
            @PathVariable String employeeCode, @RequestBody(required = false) MedicalClaimDraftRequest request) {
        MedicalClaimResponse created = service.createDraft(employeeCode, request);
        return ResponseEntity.created(URI.create(
                        "/api/v1/medical-claims/portal/employee/" + employeeCode + "/claims/" + created.id()))
                .body(created);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<Void> deleteDraft(@PathVariable String employeeCode, @PathVariable Long id) {
        service.deleteDraft(id, employeeCode);
        return ResponseEntity.noContent().build();
    }

    /** MED-3: treatment-episode fields (description/illness location/dates/continuing indicator), DRAFT-only. */
    @PatchMapping("/{id}/treatment-episode")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimResponse updateTreatmentEpisode(@PathVariable String employeeCode, @PathVariable Long id,
                                                         @RequestBody MedicalClaimTreatmentEpisodeRequest request) {
        return service.updateTreatmentEpisode(id, employeeCode, request);
    }

    /** MED-3: freezes the current bill lines into a new version and advances the claim to SUBMITTED. */
    @PostMapping("/{id}/submit")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimSubmissionResponse submit(@PathVariable String employeeCode, @PathVariable Long id) {
        return submissionService.submit(id, employeeCode);
    }

    @GetMapping("/{id}/submissions")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public List<MedicalClaimSubmissionResponse> submissionHistory(@PathVariable String employeeCode, @PathVariable Long id) {
        return submissionService.history(id, employeeCode);
    }

    /** MED-4: the employee's own claimed/ceiling/allowed/disallowed breakdown for the latest submission. */
    @GetMapping("/{id}/admissibility")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public List<MedicalClaimAdmissibilityLineResponse> admissibility(@PathVariable String employeeCode, @PathVariable Long id) {
        return submissionService.latestAdmissibility(id, employeeCode);
    }

    /** A claimant-owned, non-editable print/signature artifact - matches the frozen latest submission version. */
    @GetMapping(value = "/{id}/print", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<byte[]> print(@PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        byte[] pdf = printService.download(id, employeeCode, SecurityUtils.currentUsername(auth));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Medical-Claim-" + id + ".pdf")
                .body(pdf);
    }

    /** Part A fix: print any specific historical frozen version, not only the latest. */
    @GetMapping(value = "/{id}/submissions/{version}/print", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<byte[]> printVersion(@PathVariable String employeeCode, @PathVariable Long id,
                                                @PathVariable int version, Authentication auth) {
        byte[] pdf = printService.downloadVersion(id, version, employeeCode, SecurityUtils.currentUsername(auth));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Medical-Claim-" + id + "-v" + version + ".pdf")
                .body(pdf);
    }

    /** Part A fix: a specific historical version's admissibility breakdown, not only the latest. */
    @GetMapping("/{id}/submissions/{version}/admissibility")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public List<MedicalClaimAdmissibilityLineResponse> admissibilityForVersion(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable int version) {
        return submissionService.admissibilityForVersion(id, version, employeeCode);
    }
}
