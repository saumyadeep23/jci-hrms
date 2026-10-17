package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.AdminPasswordResetResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.auth.PasswordResetRequestService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
public class AdminPasswordResetController {
    private final ApplicationUserRepository users;
    private final RbacSecurity rbac;
    private final PasswordResetRequestService resetService;
    public AdminPasswordResetController(ApplicationUserRepository users, RbacSecurity rbac, PasswordResetRequestService resetService) { this.users = users; this.rbac = rbac; this.resetService = resetService; }

    @PostMapping("/{userId}/password-reset")
    @PreAuthorize("@rbac.hasPermission(authentication, 'USER_PASSWORD_RESET')")
    public AdminPasswordResetResponse reset(@PathVariable Long userId, Authentication authentication) {
        Long actorUserId = rbac.resolveCurrentUserId(authentication);
        if (actorUserId == null) throw new BusinessRuleViolationException("Authenticated caller has no HRMS user identity");
        if (actorUserId.equals(userId)) throw new AccessDeniedException("Administrative password reset cannot target the current user");
        var target = users.findById(userId).orElseThrow(() -> new in.gov.jci.hrms.exception.MasterDataNotFoundException("Application User", userId));
        resetService.requestAdministrativeReset(target, actorUserId);
        return new AdminPasswordResetResponse("RESET_EMAIL_SENT", "Password reset instructions were sent to the employee's official email.");
    }
}
