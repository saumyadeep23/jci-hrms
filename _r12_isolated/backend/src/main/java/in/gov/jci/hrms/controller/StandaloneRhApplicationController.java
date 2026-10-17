package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LeaveApplicationResponse;
import in.gov.jci.hrms.dto.StandaloneRhApplicationRequest;
import in.gov.jci.hrms.dto.RhEligibilityResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.StandaloneRhApplicationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@RestController
@RequestMapping("/api/leave-applications/standalone-rh")
@PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY') or hasRole('HR_ADMIN')")
public class StandaloneRhApplicationController {
    private final StandaloneRhApplicationService service;

    public StandaloneRhApplicationController(StandaloneRhApplicationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<LeaveApplicationResponse> create(@Valid @RequestBody StandaloneRhApplicationRequest request,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request,
                SecurityUtils.currentEmployeeId(authentication)));
    }

    @GetMapping("/eligibility")
    public List<RhEligibilityResponse> eligibility(@RequestParam int year, Authentication authentication) {
        return service.eligibility(SecurityUtils.currentEmployeeId(authentication), year);
    }
}
