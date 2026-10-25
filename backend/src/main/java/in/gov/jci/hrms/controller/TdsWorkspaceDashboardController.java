package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TdsWorkspaceDashboardResponse;
import in.gov.jci.hrms.service.TdsWorkspaceDashboardService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** TDS Workspace's landing Dashboard tab - role-aware: Finance/HR sections populate only when the caller holds the corresponding permission, the Employee section always does. */
@RestController
@RequestMapping("/api/v1/tds-workspace")
@PreAuthorize("isAuthenticated()")
public class TdsWorkspaceDashboardController {

    private final TdsWorkspaceDashboardService service;

    public TdsWorkspaceDashboardController(TdsWorkspaceDashboardService service) {
        this.service = service;
    }

    @GetMapping("/dashboard")
    public TdsWorkspaceDashboardResponse dashboard(Authentication authentication) {
        return service.dashboard(authentication);
    }
}
