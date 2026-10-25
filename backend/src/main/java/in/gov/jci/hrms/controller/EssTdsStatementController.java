package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TdsOverrideAuditResponse;
import in.gov.jci.hrms.dto.TdsYtdResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TdsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * "My TDS Statement" - employee self-service, ownership-only (no employeeId param, ever - same
 * pattern as EssTaxRegimeDeclarationController). Delegates to the SAME TdsService.monthlyBreakdown
 * the Bill-Section tab uses, which is governed-aware (prefers an APPROVED Salary TDS Review entry's
 * finalTds for a month when one exists) - so this statement and the Bill-Section view can never show
 * a different "approved" figure for the same month.
 */
@RestController
@RequestMapping("/api/v1/self-service/tds-statement")
@PreAuthorize("isAuthenticated()")
public class EssTdsStatementController {

    private final TdsService tdsService;

    public EssTdsStatementController(TdsService tdsService) {
        this.tdsService = tdsService;
    }

    @GetMapping
    public TdsYtdResponse statement(@RequestParam String financialYear, Authentication authentication) {
        return tdsService.monthlyBreakdown(requireCurrentEmployeeId(authentication), financialYear);
    }

    @GetMapping("/override-audit")
    public List<TdsOverrideAuditResponse> overrideAudit(@RequestParam String financialYear, Authentication authentication) {
        return tdsService.auditHistory(requireCurrentEmployeeId(authentication), financialYear);
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        return SecurityUtils.currentEmployeeId(authentication);
    }
}
