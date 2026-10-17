package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.SanctionedStrengthApprovalDto;
import in.gov.jci.hrms.dto.SanctionedStrengthAsOfResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthGroupResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthReturnDto;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SanctionedStrengthService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDate;

/**
 * Post Management R4: Sanctioned Scale Group workflow endpoints.
 *
 * <p>Security model (organisation-wide scope, same as POST-02/POST-03):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_ESTABLISHMENT_SUBMIT, POST_ESTABLISHMENT_VIEW</li>
 *   <li>Checker (HR_ADMIN): POST_ESTABLISHMENT_APPROVE, POST_ESTABLISHMENT_VIEW</li>
 *   <li>Read-only (AUDITOR, DIRECTOR, CMD): POST_ESTABLISHMENT_VIEW</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/post-management/sanctioned-strength")
public class PostSanctionedStrengthController {

    private final SanctionedStrengthService service;

    public PostSanctionedStrengthController(SanctionedStrengthService service) {
        this.service = service;
    }

    // ---------------------------------------------------------------- Approved groups (read)

    @GetMapping("/groups")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public Page<SanctionedStrengthGroupResponse> listGroups(
            @RequestParam(required = false) SanctionedGroupStatus status,
            Pageable pageable) {
        return service.searchGroups(status, pageable);
    }

    @GetMapping("/groups/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public SanctionedStrengthGroupResponse getGroup(@PathVariable Long id) {
        return service.getGroupById(id);
    }

    @GetMapping("/groups/{id}/as-of")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public SanctionedStrengthAsOfResponse getGroupAsOf(@PathVariable Long id,
            @RequestParam(required = false) LocalDate date) {
        return service.getSanctionedCountAsOf(id, date);
    }

    // ---------------------------------------------------------------- Requests (read)

    @GetMapping("/requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public Page<SanctionedStrengthRequestResponse> listRequests(
            @RequestParam(required = false) SanctionedGroupRequestStatus status,
            @RequestParam(required = false) SanctionedGroupRequestType requestType,
            @RequestParam(required = false) String submittedBy,
            @RequestParam(required = false) String requestNumber,
            Pageable pageable) {
        return service.searchRequests(status, requestType, submittedBy, requestNumber, pageable);
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public SanctionedStrengthRequestResponse getRequest(@PathVariable Long id) {
        return service.getRequestById(id);
    }

    // ---------------------------------------------------------------- Maker: submit

    @PostMapping("/requests")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
    public ResponseEntity<SanctionedStrengthRequestResponse> submit(
            @Valid @RequestBody SanctionedStrengthRequestDto dto,
            Authentication authentication) {
        String username = SecurityUtils.currentUsername(authentication);
        SanctionedStrengthRequestResponse created = service.submit(dto, username);
        return ResponseEntity
                .created(URI.create("/api/v1/post-management/sanctioned-strength/requests/" + created.id()))
                .body(created);
    }

    // ---------------------------------------------------------------- Checker: approve / reject

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
    public SanctionedStrengthRequestResponse approve(
            @PathVariable Long id,
            @Valid @RequestBody SanctionedStrengthApprovalDto dto,
            Authentication authentication) {
        return service.approve(id, dto.expectedVersion(), dto.remarks(),
                SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
    public SanctionedStrengthRequestResponse reject(
            @PathVariable Long id,
            @Valid @RequestBody SanctionedStrengthApprovalDto dto,
            Authentication authentication) {
        return service.reject(id, dto.expectedVersion(), dto.remarks(),
                SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/return")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
    public SanctionedStrengthRequestResponse returnToMaker(@PathVariable Long id,
            @Valid @RequestBody SanctionedStrengthReturnDto dto, Authentication authentication) {
        return service.returnToMaker(id, dto.expectedVersion(), dto.remarks(), SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/resubmit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
    public SanctionedStrengthRequestResponse resubmit(@PathVariable Long id, Authentication authentication) {
        return service.resubmit(id, SecurityUtils.currentUsername(authentication));
    }

    @PostMapping("/requests/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
    public SanctionedStrengthRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }
}
