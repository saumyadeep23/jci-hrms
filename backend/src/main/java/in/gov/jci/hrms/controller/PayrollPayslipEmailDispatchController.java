package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PayrollSalarySlipDispatchJobResponse;
import in.gov.jci.hrms.dto.PayslipEmailDispatchRequest;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.service.PayrollSalarySlipDispatchOrchestrator;
import in.gov.jci.hrms.service.PayrollSalarySlipDispatchService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Guarded, context-based entry point for single or whole-batch payslip emails. */
@RestController
@RequestMapping({"/api/payroll/dispatch-payslip-email", "/api/v1/payroll/dispatch-payslip-email"})
public class PayrollPayslipEmailDispatchController {
    private final PayrollBatchRepository batches;
    private final PayrollSalarySlipDispatchService dispatches;
    private final PayrollSalarySlipDispatchOrchestrator orchestrator;
    public PayrollPayslipEmailDispatchController(PayrollBatchRepository batches, PayrollSalarySlipDispatchService dispatches,
                                                  PayrollSalarySlipDispatchOrchestrator orchestrator) {
        this.batches = batches; this.dispatches = dispatches; this.orchestrator = orchestrator;
    }
    @PostMapping
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_PREPARE')")
    public PayrollSalarySlipDispatchJobResponse dispatch(@RequestBody PayslipEmailDispatchRequest request) {
        if (request.cycleYear() == null || request.cycleMonth() == null) throw new BusinessRuleViolationException("Cycle year and month are required");
        PayrollBatch batch = batches.findBySalMonthAndSalYear(request.cycleMonth(), request.cycleYear())
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", request.cycleYear() + "-" + request.cycleMonth()));
        if (batch.getStatus() != PayrollBatchStatus.DISBURSED) throw new BusinessRuleViolationException("Email dispatch is only permitted for DISBURSED payroll batches.");
        boolean single = "SINGLE".equalsIgnoreCase(request.dispatchType());
        if (single && request.employeeId() == null) throw new BusinessRuleViolationException("Employee is required for a single payslip email");
        var job = dispatches.startDispatch(batch.getId(), single ? List.of(request.employeeId()) : null, null);
        orchestrator.processAsync(job.getId());
        return PayrollSalarySlipDispatchJobResponse.from(job);
    }
}
