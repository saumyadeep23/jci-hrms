package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.OfflinePunchSync;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.OfflinePunchSyncService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Offline punch queue delivery. The employee is the authenticated principal; a batch can never carry punches for anyone else. */
@RestController
@RequestMapping("/api/attendance/punch")
public class OfflinePunchSyncController {

    private final OfflinePunchSyncService syncService;

    public OfflinePunchSyncController(OfflinePunchSyncService syncService) {
        this.syncService = syncService;
    }

    @PostMapping("/sync")
    @PreAuthorize("isAuthenticated()")
    public OfflinePunchSync.BatchResponse sync(@Valid @RequestBody OfflinePunchSync.BatchRequest request, Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated principal has no employee identity for attendance punching");
        }
        return syncService.sync(employeeId, request);
    }
}
