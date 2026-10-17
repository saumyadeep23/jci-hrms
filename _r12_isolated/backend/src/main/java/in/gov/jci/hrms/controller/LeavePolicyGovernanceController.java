package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeavePolicyGovernanceCatalog;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.AuditView;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.PreviewResult;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.ProposalRequest;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.ProposalView;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.RuleVersionView;
import in.gov.jci.hrms.service.LeavePolicyGovernanceService.RuleView;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Rules &amp; Configuration administration of the Leave policy (Gate B). Organisation-wide governance: every endpoint needs a DB-backed permission held at ALL_JCI scope (an OFFICE / HO /
 * SELF grant, the inert REGION scope and technical roles such as SYSTEM_ADMIN never qualify). The maker (LEAVE_POLICY_PROPOSE) proposes, an independent checker (LEAVE_POLICY_APPROVE)
 * decides. Rules are addressed by their business key (LEAVE_TYPE_CODE:CATEGORY); employees appear by Employee Code only; entities are never serialised.
 */
@RestController
@RequestMapping("/api/leave-policy-governance")
public class LeavePolicyGovernanceController {
    private final LeavePolicyGovernanceService service;

    public LeavePolicyGovernanceController(LeavePolicyGovernanceService service) { this.service = service; }

    public record DecisionRequest(String remarks) { }

    // ---- classification / read model ---------------------------------------------------------------------------------------------------------------

    /** The classification matrix: governed parameters (editable) and everything that is read-only (SYSTEM CONTROL, master data, derived, external). */
    @GetMapping("/catalog")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<LeavePolicyGovernanceCatalog.Entry> catalog() { return LeavePolicyGovernanceCatalog.entries(); }

    @GetMapping("/rules")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<RuleView> rules() { return service.rules(); }

    @GetMapping("/rules/{ruleKey}")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public RuleView rule(@PathVariable String ruleKey) { return service.rule(ruleKey); }

    @GetMapping("/rules/{ruleKey}/versions")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<RuleVersionView> versions(@PathVariable String ruleKey) { return service.versions(ruleKey); }

    @GetMapping("/rules/{ruleKey}/versions/{version}")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public RuleVersionView version(@PathVariable String ruleKey, @PathVariable int version) { return service.version(ruleKey, version); }

    @GetMapping("/rules/{ruleKey}/future")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<RuleVersionView> future(@PathVariable String ruleKey) { return service.future(ruleKey); }

    // ---- maker ------------------------------------------------------------------------------------------------------------------------------------------

    /** Validation preview: persists nothing. */
    @PostMapping("/preview")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_PROPOSE')")
    public PreviewResult preview(@RequestBody ProposalRequest request) { return service.preview(request); }

    @PostMapping("/proposals")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_PROPOSE')")
    public ProposalView propose(@RequestBody ProposalRequest request, Authentication a) { return service.propose(request, SecurityUtils.currentEmployeeId(a)); }

    // ---- checker ----------------------------------------------------------------------------------------------------------------------------------------

    @GetMapping("/proposals")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<ProposalView> proposals(@RequestParam(required = false) String status, @RequestParam(required = false) String ruleKey) { return service.proposals(status, ruleKey); }

    @GetMapping("/proposals/{ref}")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public ProposalView proposal(@PathVariable String ref) { return service.proposal(ref); }

    @PostMapping("/proposals/{ref}/approve")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_APPROVE')")
    public ProposalView approve(@PathVariable String ref, @RequestBody(required = false) DecisionRequest request, Authentication a) {
        return service.approve(ref, SecurityUtils.currentEmployeeId(a), request == null ? null : request.remarks());
    }

    @PostMapping("/proposals/{ref}/reject")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_APPROVE')")
    public ProposalView reject(@PathVariable String ref, @RequestBody(required = false) DecisionRequest request, Authentication a) {
        return service.reject(ref, SecurityUtils.currentEmployeeId(a), request == null ? null : request.remarks());
    }

    // ---- audit ------------------------------------------------------------------------------------------------------------------------------------------

    @GetMapping("/audit")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'LEAVE_POLICY_VIEW')")
    public List<AuditView> audit(@RequestParam(required = false) String ruleKey, @RequestParam(required = false) String proposalRef) { return service.audit(ruleKey, proposalRef); }
}
