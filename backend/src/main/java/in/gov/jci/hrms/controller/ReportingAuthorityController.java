package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.service.ReportingAuthorityService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
@RestController
@RequestMapping("/api/onboarding/reporting-authorities")
@PreAuthorize("hasAnyRole('HR_ADMIN','HR_ADMIN_PERS')")
public class ReportingAuthorityController {
    private final ReportingAuthorityService service;
    public ReportingAuthorityController(ReportingAuthorityService service) { this.service=service; }
    @GetMapping public List<ReportingAuthorityService.Mapping> list(@RequestParam(required=false) Long employeeId) { return service.list(employeeId); }
    @PostMapping public ReportingAuthorityService.Mapping create(@Valid @RequestBody ReportingAuthorityService.Request r,Authentication a) { return service.create(r,a.getName()); }
    public record EndRequest(@jakarta.validation.constraints.NotNull LocalDate endDate) {}
    @PostMapping("/{id}/end") public void end(@PathVariable Long id,@Valid @RequestBody EndRequest r,Authentication a) { service.end(id,r.endDate(),a.getName()); }
}
