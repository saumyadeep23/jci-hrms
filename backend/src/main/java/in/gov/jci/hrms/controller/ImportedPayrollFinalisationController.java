package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PayrollBatchResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.ImportedPayrollFinalisationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payroll/batches")
public class ImportedPayrollFinalisationController {
    public record Certification(@AssertTrue(message = "Certify the imported figures and outstanding payment") boolean certifiedImportedUnpaid,
                                @Size(max = 1000) String remarks) { }
    private final ImportedPayrollFinalisationService service;
    public ImportedPayrollFinalisationController(ImportedPayrollFinalisationService service) { this.service = service; }

    @PostMapping("/{batchId}/finalize-imported")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_FINALIZE')")
    public PayrollBatchResponse finalise(@PathVariable("batchId") Long batchId, @Valid @RequestBody Certification request, Authentication auth) {
        return PayrollBatchResponse.from(service.finalise(batchId, SecurityUtils.currentEmployeeId(auth), request.certifiedImportedUnpaid(), request.remarks()));
    }
}
