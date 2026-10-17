package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BulkOnboardingPreviewRequest;
import in.gov.jci.hrms.dto.InvitationResponse;
import in.gov.jci.hrms.dto.InitialAccessRequest;
import in.gov.jci.hrms.dto.OnboardingCandidateResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.auth.RbacReadModelService;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.security.onboarding.UserOnboardingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * ONBOARDING_SECURITY_REQUIREMENTS.md: onboarding authority (invite/resend/revoke/bulk) is
 * restricted to whoever holds a role granting USER_INVITE* - V94 seeds that only to SYSTEM_ADMIN
 * and HR_ADMIN, per instruction 20 ("No other functional role receives onboarding authority
 * merely because it is an ADMIN role").
 */
@RestController
@RequestMapping("/api/admin/onboarding")
public class AdminOnboardingController {

    private final UserOnboardingService onboardingService;
    private final RbacSecurity rbac;
    private final RbacReadModelService rbacReadModelService;

    public AdminOnboardingController(UserOnboardingService onboardingService, RbacSecurity rbac, RbacReadModelService rbacReadModelService) {
        this.onboardingService = onboardingService;
        this.rbac = rbac;
        this.rbacReadModelService = rbacReadModelService;
    }

    @GetMapping("/candidates/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE')")
    public OnboardingCandidateResponse preview(@PathVariable Long employeeId) {
        return new OnboardingCandidateResponse(employeeId, onboardingService.previewCandidate(employeeId));
    }

    @PostMapping("/candidates/bulk")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE')")
    public List<OnboardingCandidateResponse> previewBulk(@Valid @RequestBody BulkOnboardingPreviewRequest request) {
        List<Long> ids = request.employeeIds();
        List<in.gov.jci.hrms.security.onboarding.CandidateStatus> statuses = onboardingService.previewBulk(ids);
        return java.util.stream.IntStream.range(0, ids.size())
                .mapToObj(i -> new OnboardingCandidateResponse(ids.get(i), statuses.get(i)))
                .toList();
    }

    @PostMapping("/invite/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE')")
    public ResponseEntity<InvitationResponse> invite(@PathVariable Long employeeId,
                                                      @Valid @RequestBody(required = false) InitialAccessRequest request,
                                                      Authentication authentication) {
        Long initiatorId = requireCurrentUserId(authentication);
        List<UserOnboardingService.InitialRoleAssignment> additionalRoles = validateAdditionalRoles(request, authentication);
        var invitation = onboardingService.invite(employeeId, initiatorId, additionalRoles);
        return ResponseEntity.created(URI.create("/api/admin/onboarding/" + invitation.getId()))
                .body(InvitationResponse.from(invitation));
    }

    @PostMapping("/{invitationId}/resend")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE_RESEND')")
    public InvitationResponse resend(@PathVariable Long invitationId, Authentication authentication) {
        Long initiatorId = requireCurrentUserId(authentication);
        return InvitationResponse.from(onboardingService.resend(invitationId, initiatorId));
    }

    @PostMapping("/{invitationId}/revoke")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE_REVOKE')")
    public ResponseEntity<Void> revoke(@PathVariable Long invitationId, Authentication authentication) {
        Long actorId = requireCurrentUserId(authentication);
        onboardingService.revoke(invitationId, actorId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/bulk-invite")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_INVITE')")
    public List<Object> bulkInvite(@Valid @RequestBody BulkOnboardingPreviewRequest request, Authentication authentication) {
        Long initiatorId = requireCurrentUserId(authentication);
        return request.employeeIds().stream().<Object>map(employeeId -> {
            try {
                return InvitationResponse.from(onboardingService.invite(employeeId, initiatorId));
            } catch (BusinessRuleViolationException e) {
                return new OnboardingCandidateResponse(employeeId, onboardingService.previewCandidate(employeeId));
            }
        }).toList();
    }

    private Long requireCurrentUserId(Authentication authentication) {
        Long userId = rbac.resolveCurrentUserId(authentication);
        if (userId == null) {
            throw new BusinessRuleViolationException("Caller has no application user account - cannot attribute this action");
        }
        return userId;
    }

    private List<UserOnboardingService.InitialRoleAssignment> validateAdditionalRoles(InitialAccessRequest request, Authentication authentication) {
        List<InitialAccessRequest.AdditionalRole> requested = request == null ? List.of() : request.additionalRoles();
        if (requested.isEmpty()) return List.of();
        if (!rbac.hasPermission(authentication, RbacPermission.USER_ROLE_ASSIGN)) {
            throw new org.springframework.security.access.AccessDeniedException("Additional initial roles require USER_ROLE_ASSIGN");
        }
        var catalogue = rbacReadModelService.catalogue().stream()
                .collect(java.util.stream.Collectors.toMap(item -> item.roleCode(), item -> item));
        java.util.Set<String> roleCodes = new java.util.HashSet<>();
        return requested.stream().map(selection -> {
            var role = catalogue.get(selection.roleCode());
            if (role == null || "USER".equals(selection.roleCode())) {
                throw new BusinessRuleViolationException("Invalid additional onboarding role");
            }
            if (!roleCodes.add(selection.roleCode())) {
                throw new BusinessRuleViolationException("Duplicate additional onboarding role: " + selection.roleCode());
            }
            ScopeType scope;
            try { scope = ScopeType.valueOf(selection.scopeType()); }
            catch (IllegalArgumentException e) { throw new BusinessRuleViolationException("Invalid onboarding role scope"); }
            if (!role.applicableScopes().contains(scope.name())) {
                throw new BusinessRuleViolationException("Scope is not available for the selected role");
            }
            return new UserOnboardingService.InitialRoleAssignment(selection.roleCode(), scope);
        }).toList();
    }
}
