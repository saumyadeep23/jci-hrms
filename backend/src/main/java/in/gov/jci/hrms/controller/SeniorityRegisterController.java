package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SeniorityRegisterService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/seniority-registers")
public class SeniorityRegisterController {

    private final SeniorityRegisterService service;
    private final EmployeeRepository employees;

    public SeniorityRegisterController(SeniorityRegisterService service, EmployeeRepository employees) {
        this.service = service; this.employees = employees;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PREPARE')")
    public SeniorityRegisterResponse create(@Valid @RequestBody SeniorityRegisterCreateRequest req, Authentication auth) {
        return service.create(req, auth.getName());
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
    public List<SeniorityRegisterResponse> list() { return service.list(); }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
    public SeniorityRegisterResponse get(@PathVariable Long id) { return service.get(id); }

    @PostMapping("/{id}/entries")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PREPARE')")
    public Object addEntry(@PathVariable Long id, @Valid @RequestBody SeniorityDraftEntryRequest req, Authentication auth) {
        return service.addDraftEntry(id, req, auth.getName(), resolveRole(auth, "SENIORITY_PREPARE"));
    }

    @PostMapping("/{id}/publish-provisional")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PUBLISH_PROVISIONAL')")
    public List<SeniorityVersionEntryResponse> publishProvisional(@PathVariable Long id,
            @RequestBody(required = false) SeniorityPublishProvisionalRequest req, Authentication auth) {
        if (req == null) req = new SeniorityPublishProvisionalRequest(null);
        return service.publishProvisional(id, req, auth.getName(), "HR_ADMIN_PERS");
    }

    @GetMapping("/{id}/entries")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
    public List<SeniorityVersionEntryResponse> getEntries(@PathVariable Long id, @RequestParam(defaultValue = "PROVISIONAL") String version) {
        return service.getVersionEntries(id, version);
    }

    @PostMapping("/{id}/entries/{entryId}/representations")
    @PreAuthorize("isAuthenticated()")
    public Object submitRepresentation(@PathVariable Long id, @PathVariable Long entryId,
            @Valid @RequestBody SeniorityRepresentationSubmitRequest req, Authentication auth) {
        Long empId = SecurityUtils.currentEmployeeId(auth);
        Employee emp = employees.findById(empId).orElseThrow(() -> new MasterDataNotFoundException("Employee", empId));
        return service.submitRepresentation(id, entryId, req, emp);
    }

    @PostMapping("/{id}/representations/{repId}/decide")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
    public Object decideRepresentation(@PathVariable Long id, @PathVariable Long repId,
            @Valid @RequestBody SeniorityRepresentationDecisionRequest req, Authentication auth) {
        return service.decideRepresentation(id, repId, req, auth.getName(), "HR_ADMIN_PERS");
    }

    @PostMapping("/{id}/close-representations")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
    public SeniorityRegisterResponse closeRepresentations(@PathVariable Long id, Authentication auth) {
        return service.closeRepresentations(id, auth.getName());
    }

    @PostMapping("/{id}/final-approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_FINAL_APPROVE')")
    public SeniorityRegisterResponse finalApprove(@PathVariable Long id,
            @RequestBody(required = false) SeniorityFinalApproveRequest req, Authentication auth) {
        if (req == null) req = new SeniorityFinalApproveRequest(null, null);
        return service.finalApprove(id, req, auth.getName(), "HR_ADMIN");
    }

    @PostMapping("/{id}/publish-final")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
    public List<SeniorityVersionEntryResponse> publishFinal(@PathVariable Long id,
            @RequestBody(required = false) SeniorityPublishProvisionalRequest req, Authentication auth) {
        if (req == null) req = new SeniorityPublishProvisionalRequest(null);
        return service.publishFinal(id, req, auth.getName(), "HR_ADMIN_PERS");
    }

    @PostMapping("/{id}/extend-deadline")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_EXTEND')")
    public SeniorityRegisterResponse extendDeadline(@PathVariable Long id,
            @Valid @RequestBody SeniorityExtendRequest req, Authentication auth) {
        return service.extendRepresentationDeadline(id, req, auth.getName(), "HR_ADMIN_PERS");
    }

    @GetMapping("/{id}/representations")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
    public List<?> getRepresentations(@PathVariable Long id) { return service.getRepresentations(id); }

    @GetMapping("/{id}/audit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
    public List<SeniorityAuditResponse> getAudit(@PathVariable Long id) { return service.getAudit(id); }

    private String resolveRole(Authentication auth, String permission) {
        return "HR_MAKER_PERS";
    }
}
