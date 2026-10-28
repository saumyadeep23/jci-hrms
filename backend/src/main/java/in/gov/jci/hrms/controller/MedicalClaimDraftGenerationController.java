package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationApplyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftGenerationResponse;
import in.gov.jci.hrms.service.MedicalClaimDraftGenerationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MED-12A: the document-to-draft generation pipeline's employee-portal surface. Ownership-scoped
 * via the same {@code MEDICAL_CLAIM_SUBMIT}/{@code @claimAuthorization.portal} check as every
 * other claim sub-resource controller in this module - no new RBAC permission.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/portal/employee/{employeeCode}/claims/{id}/generation")
public class MedicalClaimDraftGenerationController {

    private final MedicalClaimDraftGenerationService service;

    public MedicalClaimDraftGenerationController(MedicalClaimDraftGenerationService service) {
        this.service = service;
    }

    /** Idempotent per the service's status-dependent rule: a COMPLETED run with unchanged inputs
     * is returned unchanged; an UNAVAILABLE/FAILED run always starts a fresh attempt. */
    @PostMapping
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimDraftGenerationResponse generate(@PathVariable String employeeCode, @PathVariable Long id) {
        return service.generate(id, employeeCode);
    }

    @GetMapping("/latest")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public ResponseEntity<MedicalClaimDraftGenerationResponse> latest(@PathVariable String employeeCode, @PathVariable Long id) {
        MedicalClaimDraftGenerationResponse response = service.latest(id, employeeCode);
        return response != null ? ResponseEntity.ok(response) : ResponseEntity.noContent().build();
    }

    @GetMapping("/{generationId}")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimDraftGenerationResponse get(@PathVariable String employeeCode, @PathVariable Long id,
                                                     @PathVariable Long generationId) {
        return service.get(id, generationId, employeeCode);
    }

    /** Re-checks the input fingerprint under the claim lock before materializing anything -
     * refuses with a clear error if the claim's documents/beneficiary changed since this run. */
    @PostMapping("/{generationId}/apply")
    @PreAuthorize("@claimAuthorization.portal(authentication, #employeeCode)")
    public MedicalClaimDraftGenerationResponse apply(@PathVariable String employeeCode, @PathVariable Long id,
                                                        @PathVariable Long generationId,
                                                        @RequestBody MedicalClaimDraftGenerationApplyRequest request) {
        return service.apply(id, generationId, employeeCode, request);
    }
}
