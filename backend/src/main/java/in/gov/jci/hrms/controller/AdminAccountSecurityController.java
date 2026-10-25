package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.AccountUnlockRequest;
import in.gov.jci.hrms.security.auth.AdminAccountSecurityService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HR_ADMIN/SYSTEM_ADMIN account-security actions (USER_UNLOCK, V248) - see AdminAccountSecurityService. */
@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("@rbac.hasPermission(authentication, 'USER_UNLOCK')")
public class AdminAccountSecurityController {

    private final AdminAccountSecurityService service;
    private final in.gov.jci.hrms.security.RbacSecurity rbac;

    public AdminAccountSecurityController(AdminAccountSecurityService service, in.gov.jci.hrms.security.RbacSecurity rbac) {
        this.service = service;
        this.rbac = rbac;
    }

    /** Unlocks a LOCKED account - mandatory reason, audited (ACCOUNT_UNLOCKED), and notifies the employee. */
    @PostMapping("/{userId}/unlock")
    public ResponseEntity<Void> unlock(@PathVariable Long userId, @Valid @RequestBody AccountUnlockRequest request, Authentication authentication) {
        Long actorUserId = rbac.resolveCurrentUserId(authentication);
        service.unlock(userId, actorUserId, request.reason());
        return ResponseEntity.noContent().build();
    }

    /** Administrator-forced logout: revokes this user's active session (and invalidates its token) right now. No-op if the user has no active session. */
    @PostMapping("/{userId}/revoke-session")
    public ResponseEntity<Void> revokeSession(@PathVariable Long userId) {
        service.revokeActiveSession(userId);
        return ResponseEntity.noContent().build();
    }
}
