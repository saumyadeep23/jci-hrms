package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BiometricReviewDecisionRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.BiometricReviewService;
import in.gov.jci.hrms.service.FaceTemplateService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Admin review queue for biometric enrolments, restricted to SYSTEM_ADMIN/HR_ADMIN via the
 * BIOMETRIC_REVIEW_VIEW/BIOMETRIC_REVIEW_APPROVE permissions (V237). Reassigning a stuck claimed
 * review is SYSTEM_ADMIN-only (hasRole, on top of the permission check) - it bypasses the normal
 * "first to claim" rule, so it needs a narrower gate than ordinary decisions.
 */
@RestController
@RequestMapping("/api/v1/admin/biometric")
public class BiometricReviewController {

    public record ReassignRequest(@NotNull Long newReviewerId) {
    }

    private final BiometricReviewService reviewService;

    public BiometricReviewController(BiometricReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_VIEW')")
    public List<FaceTemplateService.BiometricQueueRow> listQueue() {
        return reviewService.listQueue();
    }

    @GetMapping("/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_VIEW')")
    public FaceTemplateService.BiometricStatus statusFor(@PathVariable Long employeeId) {
        return reviewService.statusFor(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Biometric enrolment", employeeId));
    }

    @PostMapping("/{employeeId}/claim")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_APPROVE')")
    public void claim(@PathVariable Long employeeId, Authentication authentication) {
        reviewService.claim(employeeId, reviewer(authentication));
    }

    @PostMapping("/{employeeId}/reassign")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_APPROVE') and hasRole('SYSTEM_ADMIN')")
    public void reassign(@PathVariable Long employeeId, @Valid @RequestBody ReassignRequest request, Authentication authentication) {
        reviewService.reassign(employeeId, request.newReviewerId(), reviewer(authentication));
    }

    @PatchMapping("/{employeeId}/status")
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_APPROVE')")
    public void decide(@PathVariable Long employeeId, @Valid @RequestBody BiometricReviewDecisionRequest request, Authentication authentication) {
        Long reviewerId = reviewer(authentication);
        switch (request.status()) {
            case APPROVED -> reviewService.approve(employeeId, reviewerId);
            case REJECTED -> reviewService.reject(employeeId, reviewerId, request.reason());
            case SUSPENDED -> reviewService.suspend(employeeId, reviewerId, request.reason());
            case RE_REGISTRATION_REQUIRED -> reviewService.requireReRegistration(employeeId, reviewerId);
            case PENDING_REVIEW -> throw new BusinessRuleViolationException(
                    "Cannot set a biometric enrolment back to PENDING_REVIEW through this endpoint - the employee must re-enrol instead");
        }
    }

    /** Only the reviewer assigned to a REMOTE enrolment's review may view its clip. */
    @GetMapping(value = "/{employeeId}/media", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @PreAuthorize("@rbac.hasPermission(authentication, 'BIOMETRIC_REVIEW_APPROVE')")
    public ResponseEntity<byte[]> viewMedia(@PathVariable Long employeeId, Authentication authentication) {
        byte[] media = reviewService.viewMedia(employeeId, reviewer(authentication));
        return ResponseEntity.ok().body(media);
    }

    private Long reviewer(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve your employee record");
        }
        return employeeId;
    }
}
