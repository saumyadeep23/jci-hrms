package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.AttendancePeriodFinaliseJobService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/periods/{year}/{month}/finalise-jobs")
public class AttendancePeriodFinaliseJobController {
    private final AttendancePeriodFinaliseJobService jobs;
    public AttendancePeriodFinaliseJobController(AttendancePeriodFinaliseJobService jobs) { this.jobs = jobs; }

    @PostMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_FINALISE')")
    public AttendancePeriodFinaliseJobService.Status start(@PathVariable("year") int year, @PathVariable("month") int month, Authentication auth) {
        return jobs.start(year, month, SecurityUtils.currentEmployeeId(auth), SecurityUtils.currentUsername(auth));
    }

    @GetMapping("/current")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_FINALISE')")
    public AttendancePeriodFinaliseJobService.Status current(@PathVariable("year") int year, @PathVariable("month") int month) { return jobs.current(year, month); }

    @GetMapping("/{jobId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_FINALISE')")
    public AttendancePeriodFinaliseJobService.Status status(@PathVariable("year") int year, @PathVariable("month") int month, @PathVariable("jobId") String id) {
        return jobs.status(year, month, id);
    }
}
