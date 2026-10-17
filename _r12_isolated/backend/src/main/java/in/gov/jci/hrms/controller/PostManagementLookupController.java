package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeLookupPurpose;
import in.gov.jci.hrms.dto.EmployeeLookupResponse;
import in.gov.jci.hrms.dto.PostLookupPurpose;
import in.gov.jci.hrms.dto.PostLookupResponse;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostManagementLookupService;
import org.springframework.data.domain.Page;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Narrow, permission-protected lookups behind the Post Management searchable selectors, so the UI never asks
 * a business user for an internal employee_id / post_id.
 *
 * <p>The caller must hold the Post Management permission of the workflow the selector serves (HO/ALL_JCI scope,
 * via {@code @rbac.hasPostManagementPermission}) - the {@code purpose} parameter fixes that permission and the
 * eligible seat statuses server-side, so a movement maker cannot use this to browse roster or history data they
 * are not entitled to, and vice versa. Results are paginated (page size capped) and expose only the selector
 * fields: no personal, statutory, bank or contact data.
 */
@RestController
@RequestMapping("/api/v1/post-management/lookups")
public class PostManagementLookupController {

    private final PostManagementLookupService service;
    private final RbacSecurity rbac;

    public PostManagementLookupController(PostManagementLookupService service, RbacSecurity rbac) {
        this.service = service;
        this.rbac = rbac;
    }

    @GetMapping("/posts")
    public Page<PostLookupResponse> posts(@RequestParam(required = false) String q,
                                          @RequestParam PostLookupPurpose purpose,
                                          @RequestParam(required = false) Long incumbentEmployeeId,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "15") int size,
                                          Authentication authentication) {
        requirePermission(authentication, purpose.requiredPermission());
        return service.searchPosts(q, purpose, incumbentEmployeeId, page, size);
    }

    @GetMapping("/employees")
    public Page<EmployeeLookupResponse> employees(@RequestParam(required = false) String q,
                                                  @RequestParam EmployeeLookupPurpose purpose,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "15") int size,
                                                  Authentication authentication) {
        requirePermission(authentication, purpose.requiredPermission());
        return service.searchEmployees(q, purpose, page, size);
    }

    private void requirePermission(Authentication authentication, String permission) {
        if (!rbac.hasPostManagementPermission(authentication, permission)) {
            throw new AccessDeniedException("Missing " + permission);
        }
    }
}
