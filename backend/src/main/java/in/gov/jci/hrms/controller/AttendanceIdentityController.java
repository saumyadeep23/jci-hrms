package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.BiometricEnrollmentMode;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.AttendanceIdentityService;
import in.gov.jci.hrms.service.BiometricReviewMediaService;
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

import java.util.Base64;
import java.util.Map;

/**
 * Facial identity + local identity cache. Every self-service call is bound to the authenticated principal (JWT employee_id); no employee id, code or template travels in a
 * request for someone else. Only SYSTEM_ADMIN/HR_ADMIN can REVOKE (by employee code, permission BIOMETRIC_REVIEW_APPROVE, V237 - supersedes the narrower legacy
 * ATTENDANCE_FACE_REVOKE grant to HR_ADMIN_PERS, retired for one consistent biometric-authority policy) - nobody can view a template.
 */
@RestController
@RequestMapping("/api/attendance/identity")
public class AttendanceIdentityController {

    /** {@code remote=true} marks a REMOTE-mode enrolment (may later attach a review clip via POST .../face/review-media); omitted/false is the ordinary in-person STANDARD (embedding-only) path. */
    public record EnrolRequest(@NotBlank @Size(max = 12000) String template, @NotBlank @Size(max = 60) String modelId, boolean remote) {
    }

    /** {@code mediaBase64} is a short liveness clip/still, base64-encoded; only accepted for the caller's own PENDING_REVIEW REMOTE enrolment, and only when the feature flag is on. */
    public record ReviewMediaRequest(@NotBlank @Size(max = 8_000_000) String mediaBase64, @NotBlank @Size(max = 20) String mediaType) {
    }

    public record RevokeRequest(@NotBlank @Size(max = 30) String employeeCode, @NotBlank @Size(max = 300) String reason) {
    }

    private final AttendanceIdentityService identityService;
    private final BiometricReviewMediaService reviewMediaService;

    public AttendanceIdentityController(AttendanceIdentityService identityService, BiometricReviewMediaService reviewMediaService) {
        this.identityService = identityService;
        this.reviewMediaService = reviewMediaService;
    }

    @PostMapping("/face/enrol")
    @PreAuthorize("isAuthenticated()")
    public AttendanceIdentityService.FaceStatus enrol(@Valid @RequestBody EnrolRequest request, Authentication authentication) {
        BiometricEnrollmentMode mode = request.remote() ? BiometricEnrollmentMode.REMOTE : BiometricEnrollmentMode.STANDARD;
        return identityService.enrolOwn(principal(authentication), request.template(), request.modelId(), mode);
    }

    /** Only accepted for the caller's own PENDING_REVIEW REMOTE enrolment, and only when BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED is on. */
    @PostMapping("/face/review-media")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> attachReviewMedia(@Valid @RequestBody ReviewMediaRequest request, Authentication authentication) {
        byte[] media;
        try {
            media = Base64.getDecoder().decode(request.mediaBase64().trim());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleViolationException("BIOMETRIC_REVIEW_MEDIA_INVALID: mediaBase64 is not valid base64");
        }
        reviewMediaService.attach(principal(authentication), media, request.mediaType());
        return Map.of("captured", true);
    }

    @GetMapping("/face/status")
    @PreAuthorize("isAuthenticated()")
    public AttendanceIdentityService.FaceStatus status(Authentication authentication) {
        return identityService.statusOwn(principal(authentication));
    }

    @PostMapping("/face/revoke")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_APPROVE')")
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
