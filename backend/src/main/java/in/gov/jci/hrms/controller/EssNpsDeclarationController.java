package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.NpsDeclarationRequest;
import in.gov.jci.hrms.dto.NpsDeclarationResponse;
import in.gov.jci.hrms.dto.NpsPreviewResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.NpsDeclarationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Employee self-service NPS declaration - did not exist before the Employee Claims & Bill
 * Workspace effort (HR's NpsDeclarationController only ever exposed admin-driven endpoints,
 * requiring HR_ADMIN/HR_ADMIN_BILL/BILL_SUPERVISOR/FINANCE_ADMIN). This lets an employee preview
 * their own eligible percentage and record their own declaration; ownership is enforced here
 * (never trusting a client-supplied employeeId), reusing NpsDeclarationService's existing
 * once-per-financial-year rule unchanged.
 */
@RestController
@RequestMapping("/api/v1/self-service/nps-declaration")
@PreAuthorize("isAuthenticated()")
public class EssNpsDeclarationController {

    private final NpsDeclarationService npsDeclarationService;

    public EssNpsDeclarationController(NpsDeclarationService npsDeclarationService) {
        this.npsDeclarationService = npsDeclarationService;
    }

    @GetMapping("/preview")
    public NpsPreviewResponse preview(Authentication authentication) {
        return npsDeclarationService.preview(requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/mine")
    public List<NpsDeclarationResponse> mine(Authentication authentication) {
        return npsDeclarationService.listByEmployee(requireCurrentEmployeeId(authentication));
    }

    @PostMapping
    public ResponseEntity<NpsDeclarationResponse> declare(@Valid @RequestBody NpsDeclarationRequest request, Authentication authentication) {
        Long callerEmployeeId = requireCurrentEmployeeId(authentication);
        if (!callerEmployeeId.equals(request.employeeId())) {
            throw new BusinessRuleViolationException("Cannot declare NPS on behalf of another employee");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(npsDeclarationService.recordDeclaration(request));
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve whose NPS declaration this is");
        }
        return employeeId;
    }
}
