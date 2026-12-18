package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.service.LeaveReviewContextService;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/leave-workbench/leaves")
public class LeaveReviewContextController {
    private final LeaveReviewContextService service;
    public LeaveReviewContextController(LeaveReviewContextService service) { this.service = service; }
    @GetMapping("/{id}/review-context")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveReviewContextService.Context context(@PathVariable Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from) {
        return service.get(id, from);
    }
}
