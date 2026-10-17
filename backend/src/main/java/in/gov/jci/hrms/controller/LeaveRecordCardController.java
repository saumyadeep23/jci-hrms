package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LeaveRecordCardResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeaveRecordCardService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/leave-record-card")
@PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY') or hasRole('HR_ADMIN')")
public class LeaveRecordCardController {
    private final LeaveRecordCardService service;
    public LeaveRecordCardController(LeaveRecordCardService service) { this.service = service; }

    @GetMapping("/mine")
    public List<LeaveRecordCardResponse> mine(@RequestParam int year, Authentication authentication) {
        return service.get(SecurityUtils.currentEmployeeId(authentication), year);
    }
}
