package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostAuthorityConfigurationApprovalDto;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationRequestResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationSubmitDto;
import in.gov.jci.hrms.dto.PostAuthorityResolutionResponse;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PostAuthorityConfigurationService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.util.List;

/**
 * POST-08 Post Authority Management — maker/checker workflow and read endpoints.
 *
 * <p>Security model (all via {@code @rbac.hasPostManagementPermission}, HO/ALL_JCI scope):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_AUTHORITY_SUBMIT — createDraft, submit, withdraw</li>
 *   <li>Checker (HR_ADMIN):    POST_AUTHORITY_APPROVE — approve, reject, return</li>
 *   <li>Read-only:             POST_AUTHORITY_VIEW — all GET endpoints, including the
 *       non-mutating resolution preview</li>
 *   <li>HR_ADMIN_EST / HR_MAKER_EST: no access</li>
 * </ul>
 *
 * <p>The authority HOLDER is never accepted as input on this controller - only the sanctioned
 * post and scope. The holder is derived read-only via {@code PostAuthorityResolver}.
 */
@RestController
@RequestMapping("/api/v1/authority-configuration-requests")
public class PostAuthorityConfigurationController {

    private final PostAuthorityConfigurationService service;

    public PostAuthorityConfigurationController(PostAuthorityConfigurationService service) {
        this.service = service;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
    public ResponseEntity<PostAuthorityConfigurationRequestResponse> createDraft(
            @RequestParam PostAuthorityType authorityType,
            @RequestParam(required = false, defaultValue = "CREATE") PostAuthorityConfigurationRequestType requestType,
            @RequestParam Long postId,
            @RequestParam(required = false) Long targetConfigurationId,
            Authentication authentication) {
        PostAuthorityConfigurationRequestResponse created = service.createDraft(
                authorityType, requestType, postId, targetConfigurationId, SecurityUtils.currentUsername(authentication));
        return ResponseEntity
                .created(URI.create("/api/v1/authority-configuration-requests/" + created.id()))
                .body(created);
    }

    // ----------------------------------------------------------------- Maker: submit / resubmit

    @PostMapping("/{id}/submit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
    public PostAuthorityConfigurationRequestResponse submit(
            @PathVariable Long id,
            @Valid @RequestBody PostAuthorityConfigurationSubmitDto dto,
            Authentication authentication) {
        return service.submit(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
    public PostAuthorityConfigurationRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: approve

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
    public PostAuthorityConfigurationRequestResponse approve(
            @PathVariable Long id,
            @Valid @RequestBody PostAuthorityConfigurationApprovalDto dto,
            Authentication authentication) {
        return service.approve(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: reject

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
    public PostAuthorityConfigurationRequestResponse reject(
            @PathVariable Long id,
            @Valid @RequestBody PostAuthorityConfigurationApprovalDto dto,
            Authentication authentication) {
        return service.reject(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: return to maker

    @PostMapping("/{id}/return")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
    public PostAuthorityConfigurationRequestResponse returnToMaker(
            @PathVariable Long id,
            @Valid @RequestBody PostAuthorityConfigurationApprovalDto dto,
            Authentication authentication) {
        return service.returnToMaker(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Reads: requests

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public PostAuthorityConfigurationRequestResponse getById(@PathVariable Long id) {
        return service.getRequestById(id);
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public Page<PostAuthorityConfigurationRequestResponse> list(
            @RequestParam(required = false) PostAuthorityType authorityType,
            @RequestParam(required = false) PostAuthorityConfigurationRequestStatus status,
            Pageable pageable) {
        return service.listRequests(authorityType, status, pageable);
    }

    @GetMapping("/by-post/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public Page<PostAuthorityConfigurationRequestResponse> listByPost(
            @PathVariable Long postId,
            Pageable pageable) {
        return service.listRequestsByPost(postId, pageable);
    }

    // ----------------------------------------------------------------- Reads: landed configuration

    @GetMapping("/configurations/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public PostAuthorityConfigurationResponse getConfiguration(@PathVariable Long id) {
        return service.getConfigurationById(id);
    }

    @GetMapping("/configurations/history/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public List<PostAuthorityConfigurationResponse> getConfigurationHistory(@PathVariable Long postId) {
        return service.getConfigurationHistory(postId);
    }

    @GetMapping("/configurations")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public Page<PostAuthorityConfigurationResponse> getCurrentRegister(
            @RequestParam(required = false) PostAuthorityType authorityType,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long regionalOfficeId,
            @RequestParam(required = false) Long dpcId,
            @RequestParam(required = false) Long postId,
            @RequestParam(required = false) String holderEmployeeCode,
            Pageable pageable) {
        return service.getCurrentRegister(authorityType, departmentId, regionalOfficeId, dpcId, postId, holderEmployeeCode, pageable);
    }

    // ----------------------------------------------------------------- Resolution preview (non-mutating)

    @GetMapping("/resolve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
    public PostAuthorityResolutionResponse resolve(
            @RequestParam PostAuthorityType authorityType,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long regionalOfficeId,
            @RequestParam(required = false) Long dpcId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication authentication) {
        return service.previewResolution(authorityType, departmentId, regionalOfficeId, dpcId, asOf);
    }
}
