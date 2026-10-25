package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimAuthorityDecisionResponse;
import in.gov.jci.hrms.dto.MedicalClaimReasonRequest;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalClaimAuthorityGateService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MED-7: Mandatory Director Finance Concurrence + Managing Director Approval. Deliberately gated
 * by {@code isAuthenticated()} only - NO RBAC permission is granted to any role for these two
 * actions. The real authorization is entirely inside
 * {@link MedicalClaimAuthorityGateService}: the caller's own employee id must match whoever
 * {@code PostAuthorityResolver} currently resolves as the post holder. This is deliberate, per
 * MEDICAL_WORKFLOW_REQUIREMENTS.md: "Do not equate a general Finance role with Director Finance
 * concurrence or Managing Director approval" - granting a permission to FIN_ADMIN or similar would
 * be exactly that mistake.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/authority")
public class MedicalClaimAuthorityGateController {

    private final MedicalClaimAuthorityGateService service;

    public MedicalClaimAuthorityGateController(MedicalClaimAuthorityGateService service) {
        this.service = service;
    }

    @PostMapping("/claims/{id}/director-finance-concurrence")
    @PreAuthorize("isAuthenticated()")
    public MedicalClaimAuthorityDecisionResponse directorFinanceConcur(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.directorFinanceDecision(id, SecurityUtils.currentEmployeeId(auth), true, req.reason());
    }

    @PostMapping("/claims/{id}/director-finance-non-concurrence")
    @PreAuthorize("isAuthenticated()")
    public MedicalClaimAuthorityDecisionResponse directorFinanceNonConcur(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.directorFinanceDecision(id, SecurityUtils.currentEmployeeId(auth), false, req.reason());
    }

    @PostMapping("/claims/{id}/managing-director-approval")
    @PreAuthorize("isAuthenticated()")
    public MedicalClaimAuthorityDecisionResponse managingDirectorApprove(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.managingDirectorDecision(id, SecurityUtils.currentEmployeeId(auth), true, req.reason());
    }

    @PostMapping("/claims/{id}/managing-director-non-approval")
    @PreAuthorize("isAuthenticated()")
    public MedicalClaimAuthorityDecisionResponse managingDirectorNonApprove(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.managingDirectorDecision(id, SecurityUtils.currentEmployeeId(auth), false, req.reason());
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize("isAuthenticated()")
    public List<MedicalClaimAuthorityDecisionResponse> history(@PathVariable Long id) {
        return service.history(id);
    }
}
