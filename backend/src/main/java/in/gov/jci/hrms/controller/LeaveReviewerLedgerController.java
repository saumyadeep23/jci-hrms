package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LeaveLedgerEntryResponse;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.service.LeaveLedgerEntryService;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.List;

/** Applicant is resolved from the authorized application, never from a client employee selector. */
@RestController
@RequestMapping("/api/v1/leaves")
public class LeaveReviewerLedgerController {
    private final LeaveApplicationRepository applications;
    private final LeaveLedgerEntryService ledger;
    public LeaveReviewerLedgerController(LeaveApplicationRepository applications, LeaveLedgerEntryService ledger) {
        this.applications = applications; this.ledger = ledger;
    }
    @GetMapping("/{id}/applicant-ledger")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id) or @leaveSec.isApprover(authentication, #id) or @leaveSec.isCurrentAssignee(authentication, #id)")
    public List<LeaveLedgerEntryResponse> list(@PathVariable Long id) {
        var app = applications.findById(id).orElseThrow(() -> new BusinessRuleViolationException("Leave application not found"));
        return ledger.listForEmployee(app.getEmployee().getId());
    }
}
