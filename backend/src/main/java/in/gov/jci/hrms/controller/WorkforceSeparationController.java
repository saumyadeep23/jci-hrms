package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.WorkforceSeparationCreateRequest;
import in.gov.jci.hrms.dto.WorkforceSeparationResponse;
import in.gov.jci.hrms.entity.WorkforceSeparationAuditEntry;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.WorkforceSeparationService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/workforce-separations")
public class WorkforceSeparationController {

    private final WorkforceSeparationService service;

    public WorkforceSeparationController(WorkforceSeparationService service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_VIEW')")
    public WorkforceSeparationResponse get(@PathVariable Long id) {
        return WorkforceSeparationResponse.from(service.get(id));
    }

    @GetMapping("/{id}/audit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_VIEW')")
    public List<WorkforceSeparationAuditEntry> audit(@PathVariable Long id) {
        return service.getAudit(id);
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
    public WorkforceSeparationResponse create(@Valid @RequestBody WorkforceSeparationCreateRequest d,
            Authentication auth) {
        return WorkforceSeparationResponse.from(service.create(d, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
    public WorkforceSeparationResponse submit(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.submit(id, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
    public WorkforceSeparationResponse approve(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.approve(id, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/effect")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
    public WorkforceSeparationResponse effect(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.effect(id, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
    public WorkforceSeparationResponse withdraw(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.withdraw(id, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
    public WorkforceSeparationResponse reject(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.reject(id, SecurityUtils.currentUsername(auth)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
    public WorkforceSeparationResponse cancel(@PathVariable Long id, Authentication auth) {
        return WorkforceSeparationResponse.from(service.cancel(id, SecurityUtils.currentUsername(auth)));
    }
}
