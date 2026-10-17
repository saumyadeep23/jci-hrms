package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.StationLeaveRequestDto;
import in.gov.jci.hrms.dto.StationLeaveResponse;
import in.gov.jci.hrms.security.AttendanceAggregationSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.StationLeaveService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import in.gov.jci.hrms.dto.LeaveDecisionRequest;

@RestController
@RequestMapping("/api/station-leave")
@PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY') or hasRole('HR_ADMIN')")
public class StationLeaveController {
    private final StationLeaveService service;
    public StationLeaveController(StationLeaveService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<StationLeaveResponse> create(@Valid @RequestBody StationLeaveRequestDto request,
            Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request,
                SecurityUtils.currentEmployeeId(authentication)));
    }
    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('HR_ADMIN') or @stationLeaveSec.isSelf(authentication, #id)")
    public StationLeaveResponse submit(@PathVariable Long id, Authentication authentication) {
        return service.submit(id, SecurityUtils.currentEmployeeId(authentication));
    }
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('HR_ADMIN') or @stationLeaveSec.isSelf(authentication, #id)")
    public StationLeaveResponse cancel(@PathVariable Long id, Authentication authentication) {
        return service.cancel(id, SecurityUtils.currentEmployeeId(authentication));
    }
    @PostMapping("/{id}/sanction")
    @PreAuthorize("@stationLeaveSec.isReportingAuthority(authentication, #id)")
    public StationLeaveResponse sanction(@PathVariable Long id, @RequestBody(required = false) LeaveDecisionRequest request,
            Authentication authentication) {
        return service.sanction(id, SecurityUtils.currentEmployeeId(authentication), request != null ? request.remarks() : null);
    }
    @PostMapping("/{id}/recommend")
    @PreAuthorize("@stationLeaveSec.isReportingAuthority(authentication, #id)")
    public StationLeaveResponse recommend(@PathVariable Long id, @RequestBody(required = false) LeaveDecisionRequest request,
            Authentication authentication) {
        return service.recommend(id, SecurityUtils.currentEmployeeId(authentication), request != null ? request.remarks() : null);
    }
    @PostMapping("/{id}/reject")
    @PreAuthorize("@stationLeaveSec.isReportingAuthority(authentication, #id)")
    public StationLeaveResponse reject(@PathVariable Long id, @RequestBody LeaveDecisionRequest request,
            Authentication authentication) {
        return service.reject(id, SecurityUtils.currentEmployeeId(authentication), request.remarks());
    }
    @PostMapping("/{id}/confirm-return")
    @PreAuthorize("@stationLeaveSec.isSelf(authentication, #id)")
    public StationLeaveResponse confirmReturn(@PathVariable Long id, @RequestBody(required = false) LeaveDecisionRequest request,
            Authentication authentication) {
        return service.confirmReturn(id, SecurityUtils.currentEmployeeId(authentication), request != null ? request.remarks() : null);
    }
    @GetMapping("/mine")
    public List<StationLeaveResponse> mine(Authentication authentication) {
        return service.mine(SecurityUtils.currentEmployeeId(authentication));
    }
    @GetMapping("/inbox/mine")
    public List<StationLeaveResponse> awaitingMyAction(Authentication authentication) {
        return service.awaitingMyAction(SecurityUtils.currentEmployeeId(authentication));
    }
}
