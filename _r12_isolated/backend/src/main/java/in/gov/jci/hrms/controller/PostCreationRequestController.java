package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostApprovalRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestResponse;
import in.gov.jci.hrms.dto.PostRejectRequestDto;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PostCreationRequestService;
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

/**
 * POST-02/POST-03 maker-checker endpoints for post creation and identity changes.
 *
 * <p>POST-03 security model: all checks use {@code @rbac.hasPostManagementPermission}, which
 * requires HO or ALL_JCI scope (SELF, OFFICE, and REGION are insufficient for the
 * organisation-wide sanctioned-seat inventory).
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS): POST_REQUEST_SUBMIT, POST_REQUEST_WITHDRAW, POST_REQUEST_VIEW</li>
 *   <li>Checker (HR_ADMIN): POST_REQUEST_APPROVE, POST_REQUEST_VIEW</li>
 *   <li>Read-only (AUDITOR, DIRECTOR, CMD): POST_REQUEST_VIEW</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/post-requests")
public class PostCreationRequestController {

    private final PostCreationRequestService service;

    public PostCreationRequestController(PostCreationRequestService service) {
        this.service = service;
    }

    /** HR_ADMIN_PERS submits a new creation or identity-change request. */
    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
    public ResponseEntity<PostCreationRequestResponse> submit(
            @Valid @RequestBody PostCreationRequestDto dto,
            Authentication authentication) {
        String username = SecurityUtils.currentUsername(authentication);
        PostCreationRequestResponse created = service.submit(dto, username);
        return ResponseEntity
                .created(URI.create("/api/v1/post-requests/" + created.id()))
                .body(created);
    }

    /** Checker and read-only roles list/search requests. */
    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public Page<PostCreationRequestResponse> list(
            @RequestParam(required = false) PostCreationRequestStatus status,
            @RequestParam(required = false) PostCreationRequestType requestType,
            @RequestParam(required = false) String submittedBy,
            @RequestParam(required = false) String requestNumber,
            Pageable pageable) {
        return service.search(status, requestType, submittedBy, requestNumber, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public PostCreationRequestResponse getById(@PathVariable Long id) {
        return service.getById(id);
    }

    /** HR_ADMIN approves; enforces no-self-approval. */
    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE')")
    public PostCreationRequestResponse approve(
            @PathVariable Long id,
            @Valid @RequestBody PostApprovalRequestDto request,
            Authentication authentication) {
        return service.approve(id, request.expectedVersion(),
                request.remarks(), SecurityUtils.currentUsername(authentication));
    }

    /** HR_ADMIN rejects without allocating any identifier. */
    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE')")
    public PostCreationRequestResponse reject(
            @PathVariable Long id,
            @Valid @RequestBody PostRejectRequestDto request,
            Authentication authentication) {
        return service.reject(id, request.expectedVersion(),
                request.remarks(), SecurityUtils.currentUsername(authentication));
    }

    /** HR_ADMIN_PERS withdraws their own pending request. */
    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_WITHDRAW')")
    public PostCreationRequestResponse withdraw(
            @PathVariable Long id,
            Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentUsername(authentication));
    }
}
