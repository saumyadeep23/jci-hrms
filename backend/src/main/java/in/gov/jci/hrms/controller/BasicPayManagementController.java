package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BasicPayEligibleIncrementEntry;
import in.gov.jci.hrms.dto.BasicPayGenerateOrderRequest;
import in.gov.jci.hrms.dto.BasicPayHistoryEntry;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchDetail;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSubmitRequest;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSummary;
import in.gov.jci.hrms.dto.BasicPayRegisterEntry;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.BasicPayManagementService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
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

/**
 * Basic Pay Management (PIMS submodule). Security model: BASIC_PAY_VIEW (Register and History -
 * read-only, reaches HR_ADMIN_BILL too) and BASIC_PAY_BATCH_MANAGE (the Annual Increment Batch
 * Run, its post-batch Service Book/Payroll tracking, order generation, and Batch Run History -
 * HR_ADMIN and HR_ADMIN_PERS only). Organisation-wide function, so gated the same way as the
 * other org-wide HR back-office modules (LtcPolicyController, PostMasterController): HO/ALL_JCI
 * scope via hasPostManagementPermission, not the per-employee hasPermissionInScope check.
 */
@RestController
@RequestMapping("/api/v1/basic-pay")
public class BasicPayManagementController {

    private final BasicPayManagementService service;
    private final RbacSecurity rbac;

    public BasicPayManagementController(BasicPayManagementService service, RbacSecurity rbac) {
        this.service = service;
        this.rbac = rbac;
    }

    @GetMapping("/register")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_VIEW')")
    public Page<BasicPayRegisterEntry> register(@RequestParam(required = false) String search,
                                                 @RequestParam(required = false) Long departmentId,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOnDate,
                                                 Pageable pageable) {
        return service.register(search, departmentId, asOnDate, pageable);
    }

    @GetMapping("/employees/{employeeId}/history")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_VIEW')")
    public List<BasicPayHistoryEntry> history(@PathVariable Long employeeId) {
        return service.history(employeeId);
    }

    @GetMapping("/increment-batches/eligible")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_BATCH_MANAGE')")
    public List<BasicPayEligibleIncrementEntry> eligible(@RequestParam int incrementMonth, @RequestParam int incrementYear,
                                                           @RequestParam(required = false) Long departmentId) {
        return service.eligibleForBatch(incrementMonth, incrementYear, departmentId);
    }

    @PostMapping("/increment-batches")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_BATCH_MANAGE')")
    public BasicPayIncrementBatchSummary submitBatch(@Valid @RequestBody BasicPayIncrementBatchSubmitRequest request,
                                                      Authentication authentication) {
        return service.submitBatch(request, rbac.resolveCurrentUserId(authentication));
    }

    @PostMapping("/increment-batches/{batchId}/generate-order")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_BATCH_MANAGE')")
    public BasicPayIncrementBatchSummary generateOrder(@PathVariable Long batchId,
                                                        @Valid @RequestBody BasicPayGenerateOrderRequest request) {
        return service.generateOrder(batchId, request);
    }

    @GetMapping("/increment-batches")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_BATCH_MANAGE')")
    public Page<BasicPayIncrementBatchSummary> batchHistory(@RequestParam(required = false) Integer incrementMonth,
                                                             @RequestParam(required = false) Integer incrementYear,
                                                             @RequestParam(required = false) String employeeCode,
                                                             Pageable pageable) {
        return service.batchHistory(incrementMonth, incrementYear, employeeCode, pageable);
    }

    @GetMapping("/increment-batches/{batchId}")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'BASIC_PAY_BATCH_MANAGE')")
    public BasicPayIncrementBatchDetail batchDetail(@PathVariable Long batchId) {
        return service.batchDetail(batchId);
    }
}
