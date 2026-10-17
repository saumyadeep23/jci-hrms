package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ServiceBookEventResponse;
import in.gov.jci.hrms.service.LegacyMigrationService;
import in.gov.jci.hrms.service.StationLeaveService;
import in.gov.jci.hrms.dto.StationLeaveResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/service-book")
public class ServiceBookController {

    private final LegacyMigrationService legacyMigrationService;
    private final StationLeaveService stationLeaveService;

    public ServiceBookController(LegacyMigrationService legacyMigrationService, StationLeaveService stationLeaveService) {
        this.legacyMigrationService = legacyMigrationService;
        this.stationLeaveService = stationLeaveService;
    }

    /**
     * Own Service Book (SELF), or another employee's when the caller holds the DB-backed SERVICE_BOOK_VIEW permission in a scope that covers that employee (ALL_JCI / OFFICE / HO;
     * REGION fails closed). Not tied to any JWT role name, so SYSTEM_ADMIN gets nothing from being SYSTEM_ADMIN.
     */
    @GetMapping("/{employeeId}/timeline")
    @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'SERVICE_BOOK_VIEW', #employeeId)")
    public List<ServiceBookEventResponse> timeline(@PathVariable Long employeeId) {
        return legacyMigrationService.getServiceBookTimeline(employeeId);
    }

    @GetMapping("/{employeeId}/station-leave-log")
    @PreAuthorize("@employeeLogSec.canView(authentication, #employeeId)")
    public List<StationLeaveResponse> stationLeaveLog(@PathVariable Long employeeId) {
        return stationLeaveService.employeeLog(employeeId);
    }
}
