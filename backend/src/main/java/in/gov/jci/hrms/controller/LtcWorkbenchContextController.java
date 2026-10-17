package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.LtcIntegrationContext;
import in.gov.jci.hrms.service.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.time.LocalDate;

/** Read-only source validation for the routed HR workbench. */
@RestController
@RequestMapping("/api/v1/ltc/workbench")
public class LtcWorkbenchContextController {
    private final LtcApplicationService applications;
    private final LtcIntegrationService integrations;
    public LtcWorkbenchContextController(LtcApplicationService applications,LtcIntegrationService integrations) {
        this.applications=applications;this.integrations=integrations;
    }
    @GetMapping("/applications/{id}/context")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LTC_APPLICATION_VIEW')")
    public LtcIntegrationContext context(@PathVariable Long id) {
        var a=applications.getApplication(id);
        return integrations.resolveFullContext(a.employeeInternalId(),a.almsLeaveApplicationId(),a.journeyMode(),
                a.travelCategory(),a.journeyBusinessDate()==null?LocalDate.now(LtcEntitlementService.IST):a.journeyBusinessDate());
    }
}
