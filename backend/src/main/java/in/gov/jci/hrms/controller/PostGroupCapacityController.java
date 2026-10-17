package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostGroupAssignmentResponse;
import in.gov.jci.hrms.dto.PostGroupCapacityResponse;
import in.gov.jci.hrms.dto.PostGroupUnmappedPostResponse;
import in.gov.jci.hrms.service.PostGroupCapacityService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Release 5: read-only capacity diagnostics and assignment-history endpoints. */
@RestController
@RequestMapping("/api/v1/post-management/group-capacity")
public class PostGroupCapacityController {

    private final PostGroupCapacityService service;

    public PostGroupCapacityController(PostGroupCapacityService service) {
        this.service = service;
    }

    /** Capacity diagnostics for one sanctioned scale group as of a business date. */
    @GetMapping("/groups/{groupId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public PostGroupCapacityResponse getCapacity(
            @PathVariable Long groupId,
            @RequestParam(required = false) LocalDate asOf) {
        return service.getCapacity(groupId, asOf);
    }

    /** Assignment history for a single post. */
    @GetMapping("/posts/{postId}/assignments")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public List<PostGroupAssignmentResponse> getAssignmentHistory(@PathVariable Long postId) {
        return service.getAssignmentHistory(postId);
    }

    /** Read-only legacy reconciliation queue; makers submit a normal identity-change request to map a post. */
    @GetMapping("/unmapped-posts")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
    public Page<PostGroupUnmappedPostResponse> getUnmappedPosts(
            @RequestParam(required = false) LocalDate asOf, Pageable pageable) {
        return service.getUnmappedPosts(asOf, pageable);
    }

}
