package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LtcAuditEntry;
import in.gov.jci.hrms.dto.LtcGovtNotificationRequest;
import in.gov.jci.hrms.dto.LtcGovtNotificationResponse;
import in.gov.jci.hrms.dto.LtcRegisterEntry;
import in.gov.jci.hrms.dto.LtcReportSummary;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcGovtNotificationStatus;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.LtcAuditService;
import in.gov.jci.hrms.service.LtcGovtNotificationService;
import in.gov.jci.hrms.service.LtcRegisterService;
import in.gov.jci.hrms.service.LtcReportService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * LTC-9 Register, Reporting, Audit & Government Rule Administration controller.
 *
 * <p>PIMS → LTC sub-module. All endpoints require explicit LTC_* permissions.
 * SYSTEM_ADMIN has no implicit LTC business authority.
 *
 * <p>Paths:
 * <ul>
 *   <li>GET  /api/v1/ltc/register                 — paginated register</li>
 *   <li>GET  /api/v1/ltc/register/export           — CSV export</li>
 *   <li>GET  /api/v1/ltc/reports/summary           — dashboard summary</li>
 *   <li>GET  /api/v1/ltc/audit/{applicationId}     — audit trail</li>
 *   <li>GET  /api/v1/ltc/govt-notifications        — list notifications</li>
 *   <li>POST /api/v1/ltc/govt-notifications        — submit notification</li>
 *   <li>POST /api/v1/ltc/govt-notifications/{id}/approve</li>
 *   <li>POST /api/v1/ltc/govt-notifications/{id}/reject</li>
 *   <li>POST /api/v1/ltc/govt-notifications/{id}/revoke</li>
 *   <li>POST /api/v1/ltc/govt-notifications/{id}/amend</li>
 *   <li>GET  /api/v1/ltc/govt-notifications/{id}</li>
 *   <li>GET  /api/v1/ltc/govt-notifications/effective — currently effective approved notifications</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/ltc")
public class LtcRegisterController {

    private final LtcRegisterService registerService;
    private final LtcReportService reportService;
    private final LtcAuditService auditService;
    private final LtcGovtNotificationService notificationService;
    private final RbacSecurity rbac;

    public LtcRegisterController(
            LtcRegisterService registerService,
            LtcReportService reportService,
            LtcAuditService auditService,
            LtcGovtNotificationService notificationService,
            RbacSecurity rbac) {
        this.registerService = registerService;
        this.reportService = reportService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.rbac = rbac;
    }

    // ============================================================
    // LTC Register
    // ============================================================

    @GetMapping("/register")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_REGISTER_VIEW')")
    public Page<LtcRegisterEntry> getRegister(
            @RequestParam(required = false) String employeeCode,
            @RequestParam(required = false) String ltcType,
            @RequestParam(required = false) LtcApplicationStatus status,
            @RequestParam(required = false) Integer blockStartYear,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate journeyFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate journeyTo,
            Pageable pageable) {
        return registerService.findRegister(employeeCode, ltcType, status, blockStartYear, journeyFrom, journeyTo, pageable);
    }

    @GetMapping("/register/export")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_REGISTER_VIEW')")
    public ResponseEntity<byte[]> exportRegisterCsv(
            @RequestParam(required = false) String employeeCode,
            @RequestParam(required = false) String ltcType,
            @RequestParam(required = false) LtcApplicationStatus status,
            @RequestParam(required = false) Integer blockStartYear,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate journeyFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate journeyTo) {
        byte[] csv = registerService.exportCsv(employeeCode, ltcType, status, blockStartYear, journeyFrom, journeyTo);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ltc-register.csv\"")
                .body(csv);
    }

    // ============================================================
    // Reports / Dashboard
    // ============================================================

    @GetMapping("/reports/summary")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_REPORT_VIEW')")
    public LtcReportSummary getReportSummary() {
        return reportService.buildSummary();
    }

    // ============================================================
    // Audit
    // ============================================================

    @GetMapping("/audit/{applicationId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_AUDIT_VIEW')")
    public List<LtcAuditEntry> getAuditTrail(@PathVariable Long applicationId) {
        return auditService.getAuditTrail(applicationId);
    }

    // ============================================================
    // Government Rule Administration
    // ============================================================

    @GetMapping("/govt-notifications")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public Page<LtcGovtNotificationResponse> listNotifications(
            @RequestParam(required = false) LtcGovtNotificationStatus status,
            Pageable pageable) {
        return notificationService.list(status, pageable);
    }

    @GetMapping("/govt-notifications/effective")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public List<LtcGovtNotificationResponse> effectiveNotifications(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return notificationService.listEffective(asOf != null ? asOf : LocalDate.now());
    }

    @GetMapping("/govt-notifications/{id}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_POLICY_VIEW')")
    public LtcGovtNotificationResponse getNotification(@PathVariable Long id) {
        return notificationService.get(id);
    }

    @PostMapping("/govt-notifications")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_GOVT_NOTIFICATION_SUBMIT')")
    public ResponseEntity<LtcGovtNotificationResponse> submitNotification(
            @Valid @RequestBody LtcGovtNotificationRequest req,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return ResponseEntity.ok(notificationService.submit(req, userId));
    }

    @PostMapping("/govt-notifications/{id}/approve")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_GOVT_NOTIFICATION_APPROVE')")
    public LtcGovtNotificationResponse approveNotification(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return notificationService.approve(id, userId, body.getOrDefault("remarks", ""));
    }

    @PostMapping("/govt-notifications/{id}/reject")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_GOVT_NOTIFICATION_APPROVE')")
    public LtcGovtNotificationResponse rejectNotification(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return notificationService.reject(id, userId, body.getOrDefault("remarks", ""));
    }

    @PostMapping("/govt-notifications/{id}/revoke")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_GOVT_NOTIFICATION_APPROVE')")
    public LtcGovtNotificationResponse revokeNotification(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return notificationService.revoke(id, userId, body.getOrDefault("remarks", ""));
    }

    @PostMapping("/govt-notifications/{id}/amend")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'LTC_GOVT_NOTIFICATION_SUBMIT')")
    public LtcGovtNotificationResponse amendNotification(
            @PathVariable Long id,
            @Valid @RequestBody LtcGovtNotificationRequest req,
            Authentication auth) {
        Long userId = rbac.resolveCurrentUserId(auth);
        return notificationService.amend(id, req, userId);
    }
}
