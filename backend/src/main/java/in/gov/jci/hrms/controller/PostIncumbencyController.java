package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.IncumbencyHistoryResponse;
import in.gov.jci.hrms.service.PostMovementService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * POST-07 read-only incumbency history endpoints.
 * All require POST_MOVEMENT_VIEW permission.
 */
@RestController
@RequestMapping("/api/v1/post-incumbency")
public class PostIncumbencyController {

    private final PostMovementService service;

    public PostIncumbencyController(PostMovementService service) {
        this.service = service;
    }

    @GetMapping("/by-post/{postId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public List<IncumbencyHistoryResponse> byPost(@PathVariable Long postId) {
        return service.getIncumbencyByPost(postId);
    }

    @GetMapping("/by-employee/{employeeId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
    public List<IncumbencyHistoryResponse> byEmployee(@PathVariable Long employeeId) {
        return service.getIncumbencyByEmployee(employeeId);
    }
}
