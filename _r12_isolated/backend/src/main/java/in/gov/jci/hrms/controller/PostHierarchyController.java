package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostHierarchyDiagnosticsResponse;
import in.gov.jci.hrms.dto.PostHierarchyPreviewResponse;
import in.gov.jci.hrms.service.PostHierarchyDiagnosticService;
import in.gov.jci.hrms.service.PostHierarchyPreviewService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only hierarchy governance endpoints — diagnostics scan and request impact preview.
 *
 * <p>Both endpoints are gated on POST_REQUEST_VIEW (the same permission as the post
 * request list), meaning any user who can view post requests can also view diagnostics.
 * No write operations are exposed here.
 */
@RestController
@RequestMapping("/api/v1/post-management/hierarchy")
public class PostHierarchyController {

    private final PostHierarchyDiagnosticService diagnosticService;
    private final PostHierarchyPreviewService previewService;

    public PostHierarchyController(PostHierarchyDiagnosticService diagnosticService,
                                   PostHierarchyPreviewService previewService) {
        this.diagnosticService = diagnosticService;
        this.previewService = previewService;
    }

    /**
     * Full hierarchy diagnostics scan across all active posts.
     *
     * <p>Re-runs a complete scan on every call — not cached.
     * Permission: POST_REQUEST_VIEW at org scope.
     */
    @GetMapping("/diagnostics")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public ResponseEntity<PostHierarchyDiagnosticsResponse> diagnostics() {
        return ResponseEntity.ok(diagnosticService.diagnose());
    }

    /**
     * Hierarchy impact preview for a specific pending Post Creation or Identity Change request.
     *
     * <p>Returns an immutable-snapshot preview: current state vs proposed state, affected
     * descendants, incumbent status, and routing impact warnings.
     * Permission: POST_REQUEST_VIEW at org scope.
     */
    @GetMapping("/preview/{requestId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
    public ResponseEntity<PostHierarchyPreviewResponse> preview(@PathVariable Long requestId) {
        return ResponseEntity.ok(previewService.preview(requestId));
    }
}
