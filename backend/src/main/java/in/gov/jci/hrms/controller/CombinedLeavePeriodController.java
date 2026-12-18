package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.CombinedLeavePeriodService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/leave-applications/combined/period")
@PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY') or hasRole('HR_ADMIN')")
public class CombinedLeavePeriodController {
    private final CombinedLeavePeriodService service;
    public CombinedLeavePeriodController(CombinedLeavePeriodService service){this.service=service;}
    @PostMapping("/preview") public CombinedLeavePeriodService.Preview preview(@Valid @RequestBody CombinedLeavePeriodRequest r,Authentication auth){return service.preview(r,SecurityUtils.currentEmployeeId(auth));}
    @PostMapping public LeaveApplicationResponse submit(@Valid @RequestBody CombinedLeavePeriodRequest r,Authentication auth){return service.submit(r,SecurityUtils.currentEmployeeId(auth));}
}
