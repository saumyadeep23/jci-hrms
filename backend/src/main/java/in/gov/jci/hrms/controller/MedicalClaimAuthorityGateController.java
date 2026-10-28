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

/** Medical DF/MD decisions require the effective post holder before claim lookup; service checks remain authoritative. History requires ownership, scoped reviewer access, or that post authority. */
@RestController
@RequestMapping("/api/v1/medical-claims/authority")
public class MedicalClaimAuthorityGateController {

    private final MedicalClaimAuthorityGateService service;

    public MedicalClaimAuthorityGateController(MedicalClaimAuthorityGateService service) {
        this.service = service;
    }

    @PostMapping("/claims/{id}/director-finance-concurrence")
    @PreAuthorize("@claimAuthorization.directorFinanceClaim(authentication, #id)")
    public MedicalClaimAuthorityDecisionResponse directorFinanceConcur(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.directorFinanceDecision(id, SecurityUtils.currentEmployeeId(auth), true, req.reason());
    }

    @PostMapping("/claims/{id}/director-finance-non-concurrence")
    @PreAuthorize("@claimAuthorization.directorFinanceClaim(authentication, #id)")
    public MedicalClaimAuthorityDecisionResponse directorFinanceNonConcur(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.directorFinanceDecision(id, SecurityUtils.currentEmployeeId(auth), false, req.reason());
    }

    @PostMapping("/claims/{id}/managing-director-approval")
    @PreAuthorize("@claimAuthorization.managingDirectorClaim(authentication, #id)")
    public MedicalClaimAuthorityDecisionResponse managingDirectorApprove(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.managingDirectorDecision(id, SecurityUtils.currentEmployeeId(auth), true, req.reason());
    }

    @PostMapping("/claims/{id}/managing-director-non-approval")
    @PreAuthorize("@claimAuthorization.managingDirectorClaim(authentication, #id)")
    public MedicalClaimAuthorityDecisionResponse managingDirectorNonApprove(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.managingDirectorDecision(id, SecurityUtils.currentEmployeeId(auth), false, req.reason());
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize("@claimAuthorization.authorityHistory(authentication, #id)")
    public List<MedicalClaimAuthorityDecisionResponse> history(@PathVariable Long id) {
        return service.history(id);
    }
}
