package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.RosterMappingApprovalDto;
import in.gov.jci.hrms.dto.RosterMappingRequestResponse;
import in.gov.jci.hrms.dto.RosterMappingResponse;
import in.gov.jci.hrms.dto.RosterMappingSubmitDto;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PostRosterMappingService;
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
 * POST-06 DoPT Roster Mapping — maker/checker workflow and read endpoints.
 *
 * <p>Security model (all via {@code @rbac.hasPostManagementPermission}, HO/ALL_JCI scope):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_ROSTER_SUBMIT — createDraft, submit, withdraw</li>
 *   <li>Checker (HR_ADMIN):    POST_ROSTER_APPROVE — approve, reject</li>
 *   <li>Read-only:             POST_ROSTER_VIEW — all GET endpoints</li>
 *   <li>HR_ADMIN_EST / HR_MAKER_EST: no access</li>
 * </ul>
 *
 * <p>The system never calculates, auto-allocates, or infers roster points/categories.
 */
@RestController
@RequestMapping("/api/v1/roster-mapping-requests")
public class PostRosterMappingController {

    private final PostRosterMappingService service;

    public PostRosterMappingController(PostRosterMappingService service) {
        this.service = service;
    }

    // ----------------------------------------------------------------- Maker: create draft

    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
    public ResponseEntity<RosterMappingRequestResponse> createDraft(
            @RequestParam Long postId,
            Authentication authentication) {
        RosterMappingRequestResponse created =
                service.createDraft(postId, SecurityUtils.currentUsername(authentication));
        return ResponseEntity
                .created(URI.create("/api/v1/roster-mapping-requests/" + created.id()))
                .body(created);
    }

    // ----------------------------------------------------------------- Maker: submit

    @PostMapping("/{id}/submit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
    public RosterMappingRequestResponse submit(
            @PathVariable Long id,
            @Valid @RequestBody RosterMappingSubmitDto dto,
            Authentication authentication) {
        return service.submit(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Maker: withdraw

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
    public RosterMappingRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: approve

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_APPROVE')")
    public RosterMappingRequestResponse approve(
            @PathVariable Long id,
            @Valid @RequestBody RosterMappingApprovalDto dto,
            Authentication authentication) {
        return service.approve(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Checker: reject

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_APPROVE')")
    public RosterMappingRequestResponse reject(
            @PathVariable Long id,
            @Valid @RequestBody RosterMappingApprovalDto dto,
            Authentication authentication) {
        return service.reject(id, dto, SecurityUtils.currentUsername(authentication));
    }

    // ----------------------------------------------------------------- Reads: requests

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public RosterMappingRequestResponse getById(@PathVariable Long id) {
        return service.getRequestById(id);
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public Page<RosterMappingRequestResponse> list(
            @RequestParam(required = false) PostRosterMappingRequestStatus status,
            Pageable pageable) {
        return service.listRequests(status, pageable);
    }

    @GetMapping("/by-post/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public Page<RosterMappingRequestResponse> listByPost(
            @PathVariable Long postId,
            Pageable pageable) {
        return service.listRequestsByPost(postId, pageable);
    }

    // ----------------------------------------------------------------- Reads: current mapping and history

    @GetMapping("/current/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public RosterMappingResponse getCurrentMapping(@PathVariable Long postId) {
        return service.getCurrentMapping(postId);
    }

    @GetMapping("/as-of/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public RosterMappingResponse getMappingAsOf(
            @PathVariable Long postId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.getMappingAsOf(postId, asOf);
    }

    @GetMapping("/history/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public List<RosterMappingResponse> getMappingHistory(@PathVariable Long postId) {
        return service.getMappingHistory(postId);
    }
}
