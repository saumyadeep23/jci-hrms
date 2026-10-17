package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementRequestResponse;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PostMovementService;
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
import java.util.List;

/**
 * POST-07 Movement request maker/checker workflow.
 *
 * <p>Security model (all via {@code @rbac.hasPostManagementPermission}, HO/ALL_JCI scope):
 * <ul>
 *   <li>Maker (HR_ADMIN_PERS):  POST_MOVEMENT_SUBMIT — createDraft, submit, withdraw</li>
 *   <li>Checker (HR_ADMIN):     POST_MOVEMENT_APPROVE — approve, reject, cancel, activate</li>
 *   <li>Read-only:              POST_MOVEMENT_VIEW — all GET endpoints</li>
 *   <li>HR_ADMIN_EST / HR_MAKER_EST: no access</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/movement-requests")
public class PostMovementController {

    private final PostMovementService service;

    public PostMovementController(PostMovementService service) {
        this.service = service;
    }

    // ================================================================ maker actions

    @PostMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
    public ResponseEntity<MovementRequestResponse> createDraft(
            @RequestParam PostMovementType movementType,
            @RequestParam Long employeeId,
            @RequestParam(required = false) Long sourcePostId,
            @RequestParam(required = false) Long destinationPostId,
            Authentication auth) {
        MovementRequestResponse resp = service.createDraft(
                movementType, employeeId, sourcePostId, destinationPostId,
                SecurityUtils.currentUsername(auth));
        return ResponseEntity.created(URI.create("/api/v1/movement-requests/" + resp.id())).body(resp);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
    public MovementRequestResponse submit(@PathVariable Long id,
                                           @Valid @RequestBody MovementSubmitDto dto,
                                           Authentication auth) {
        return service.submit(id, dto, SecurityUtils.currentUsername(auth));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
    public MovementRequestResponse withdraw(@PathVariable Long id, Authentication auth) {
        return service.withdraw(id, SecurityUtils.currentUsername(auth));
    }

    // ================================================================ checker actions

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
    public MovementRequestResponse approve(@PathVariable Long id,
                                            @Valid @RequestBody MovementApprovalDto dto,
                                            Authentication auth) {
        return service.approve(id, dto, SecurityUtils.currentUsername(auth));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
    public MovementRequestResponse reject(@PathVariable Long id,
                                           @Valid @RequestBody MovementApprovalDto dto,
                                           Authentication auth) {
        return service.reject(id, dto, SecurityUtils.currentUsername(auth));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
    public MovementRequestResponse cancel(@PathVariable Long id,
                                           @RequestParam(required = false) String remarks,
                                           Authentication auth) {
        return service.cancel(id, remarks, SecurityUtils.currentUsername(auth));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
    public MovementRequestResponse activate(@PathVariable Long id, Authentication auth) {
        return service.activate(id, SecurityUtils.currentUsername(auth));
    }

    // ================================================================ read operations

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public MovementRequestResponse getById(@PathVariable Long id) {
        return service.getById(id);
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public Page<MovementRequestResponse> list(
            @RequestParam(required = false) List<PostMovementRequestStatus> statuses,
            Pageable pageable) {
        return service.listRequests(statuses, pageable);
    }

    @GetMapping("/by-employee/{employeeId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public Page<MovementRequestResponse> listByEmployee(@PathVariable Long employeeId, Pageable pageable) {
        return service.listByEmployee(employeeId, pageable);
    }

    @GetMapping("/by-post/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public Page<MovementRequestResponse> listByPost(@PathVariable Long postId, Pageable pageable) {
        return service.listByPost(postId, pageable);
    }
}
