package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.AttendanceIdentityService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Facial identity + local identity cache. Every self-service call is bound to the authenticated principal (JWT employee_id); no employee id, code or template travels in a
 * request for someone else. HR can only REVOKE (by employee code, permission ATTENDANCE_FACE_REVOKE) - nobody can view a template.
 */
@RestController
@RequestMapping("/api/attendance/identity")
public class AttendanceIdentityController {

    public record EnrolRequest(@NotBlank @Size(max = 12000) String template, @NotBlank @Size(max = 60) String modelId) {
    }

    public record RevokeRequest(@NotBlank @Size(max = 30) String employeeCode, @NotBlank @Size(max = 300) String reason) {
    }

    private final AttendanceIdentityService identityService;

    public AttendanceIdentityController(AttendanceIdentityService identityService) {
        this.identityService = identityService;
    }

    @PostMapping("/face/enrol")
    @PreAuthorize("isAuthenticated()")
    public AttendanceIdentityService.FaceStatus enrol(@Valid @RequestBody EnrolRequest request, Authentication authentication) {
        return identityService.enrolOwn(principal(authentication), request.template(), request.modelId());
    }

    @GetMapping("/face/status")
    @PreAuthorize("isAuthenticated()")
    public AttendanceIdentityService.FaceStatus status(Authentication authentication) {
        return identityService.statusOwn(principal(authentication));
    }

    @PostMapping("/face/revoke")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_FACE_REVOKE')")
    public Map<String, Object> revoke(@Valid @RequestBody RevokeRequest request, Authentication authentication) {
        boolean revoked = identityService.revoke(request.employeeCode(), SecurityUtils.currentEmployeeId(authentication), request.reason());
        return Map.of("revoked", revoked);
    }

    /** Local identity cache for the caller's own APPROVED device. Never cached by intermediaries. */
    @GetMapping("/cache")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AttendanceIdentityService.IdentityCache> cache(@RequestParam("deviceId") String deviceId, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(identityService.issueCache(principal(authentication), deviceId));
    }

    private Long principal(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated principal has no employee identity");
        }
        return employeeId;
    }
}
