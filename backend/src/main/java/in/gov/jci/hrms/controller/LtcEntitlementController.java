package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LtcEntitlementHistoryEntry;
import in.gov.jci.hrms.dto.LtcEntitlementSummary;
import in.gov.jci.hrms.dto.LtcSanctionCommand;
import in.gov.jci.hrms.dto.LtcSanctionResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.LtcEntitlementService;
import in.gov.jci.hrms.service.LtcSanctionService;
import org.springframework.format.annotation.DateTimeFormat;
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
 * LTC-2 / LTC-6 entitlement and sanction ledger endpoints.
 *
 * <p>Security model:
 * <ul>
 *   <li>HR_ADMIN_PERS / HR_ADMIN: LTC_ENTITLEMENT_MANAGE, LTC_SANCTION_CREATE</li>
 *   <li>HR_ADMIN_PERS / HR_ADMIN / AUDITOR / DIRECTOR / CMD: LTC_ENTITLEMENT_VIEW, LTC_SANCTION_VIEW</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/ltc")
public class LtcEntitlementController {

    private final LtcEntitlementService entitlementService;
    private final LtcSanctionService sanctionService;
    private final RbacSecurity rbac;
    private final EmployeeRepository employeeRepository;

    public LtcEntitlementController(LtcEntitlementService entitlementService,
                                    LtcSanctionService sanctionService,
                                    RbacSecurity rbac,
                                    EmployeeRepository employeeRepository) {
        this.entitlementService = entitlementService;
        this.sanctionService = sanctionService;
        this.rbac = rbac;
        this.employeeRepository = employeeRepository;
    }

    // ---- Entitlement endpoints --------------------------------------------------

    @PostMapping("/entitlement/{employeeId}/refresh")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> refreshEntitlement(
            @PathVariable Long employeeId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication auth) {

        LocalDate evalDate = asOf != null ? asOf : LocalDate.now(LtcEntitlementService.IST);
        return ResponseEntity.ok(entitlementService.generateOrRefresh(employeeId, evalDate));
    }

    @GetMapping("/entitlement/{employeeId}/summary")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcEntitlementSummary> getEntitlementSummary(
            @PathVariable Long employeeId, Authentication auth) {
        return ResponseEntity.ok(entitlementService.buildSummary(employeeId));
    }

    // ---- Employee-code-based endpoints (HR GUI — never exposes DB employee ID) ---

    @PostMapping("/entitlement/by-code/{employeeCode}/refresh")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> refreshByCode(
            @PathVariable String employeeCode,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication auth) {

        LocalDate evalDate = asOf != null ? asOf : LocalDate.now(LtcEntitlementService.IST);
        return ResponseEntity.ok(entitlementService.generateOrRefresh(resolveCode(employeeCode), evalDate));
    }

    @GetMapping("/entitlement/by-code/{employeeCode}/summary")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<LtcEntitlementSummary> getSummaryByCode(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(entitlementService.buildSummary(resolveCode(employeeCode)));
    }

    private Long resolveCode(String employeeCode) {
        return employeeRepository.findByEmployeeCode(employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: " + employeeCode))
                .getId();
    }

    @PostMapping("/entitlement/{entitlementId}/reserve")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> reserve(
            @PathVariable Long entitlementId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication auth) {

        LocalDate today = asOf != null ? asOf : LocalDate.now(LtcEntitlementService.IST);
        var ent = entitlementService.reserve(entitlementId, today);
        return ResponseEntity.ok(entitlementService.buildSummary(ent.getEmployee().getId()));
    }

    @PostMapping("/entitlement/{entitlementId}/release")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> release(
            @PathVariable Long entitlementId, Authentication auth) {
        var ent = entitlementService.release(entitlementId);
        return ResponseEntity.ok(entitlementService.buildSummary(ent.getEmployee().getId()));
    }

    // ---- HR administrative: Mark Unavailable / Restore --------------------------

    @PostMapping("/entitlement/{entitlementId}/mark-unavailable")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> markUnavailable(
            @PathVariable Long entitlementId,
            @RequestBody Map<String, String> body,
            Authentication auth) {
        var ent = entitlementService.markUnavailable(entitlementId, body.get("reason"));
        return ResponseEntity.ok(entitlementService.buildSummary(ent.getEmployee().getId()));
    }

    @PostMapping("/entitlement/{entitlementId}/restore")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_MANAGE + "')")
    public ResponseEntity<LtcEntitlementSummary> restoreAvailability(
            @PathVariable Long entitlementId,
            @RequestBody Map<String, String> body,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Authentication auth) {
        LocalDate evalDate = asOf != null ? asOf : LocalDate.now(LtcEntitlementService.IST);
        var ent = entitlementService.restoreAvailability(entitlementId, body.get("reason"), evalDate);
        return ResponseEntity.ok(entitlementService.buildSummary(ent.getEmployee().getId()));
    }

    @GetMapping("/entitlement/{entitlementId}/history")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_ENTITLEMENT_VIEW + "')")
    public ResponseEntity<List<LtcEntitlementHistoryEntry>> entitlementHistory(
            @PathVariable Long entitlementId, Authentication auth) {
        return ResponseEntity.ok(entitlementService.getHistory(entitlementId));
    }

    // ---- Sanction endpoints -----------------------------------------------------

    @PostMapping("/sanction")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_SANCTION_CREATE + "')")
    public ResponseEntity<LtcSanctionResponse> sanctionAndConsume(
            @RequestBody LtcSanctionCommand command, Authentication auth) {
        return ResponseEntity.ok(sanctionService.sanctionAndConsume(command));
    }

    @GetMapping("/sanction/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_SANCTION_VIEW + "')")
    public ResponseEntity<LtcSanctionResponse> getSanction(
            @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(sanctionService.getSanction(id));
    }

    @GetMapping("/sanction/by-reference/{reference}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_SANCTION_VIEW + "')")
    public ResponseEntity<LtcSanctionResponse> getSanctionByReference(
            @PathVariable String reference, Authentication auth) {
        return ResponseEntity.ok(sanctionService.getSanctionByReference(reference));
    }

    @GetMapping("/sanction/history/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, '" + RbacPermission.LTC_SANCTION_VIEW + "')")
    public ResponseEntity<List<LtcSanctionResponse>> getSanctionHistory(
            @PathVariable Long employeeId, Authentication auth) {
        return ResponseEntity.ok(sanctionService.getSanctionHistory(employeeId));
    }
}
