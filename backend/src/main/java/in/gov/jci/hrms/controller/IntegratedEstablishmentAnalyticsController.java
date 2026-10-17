package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EstablishmentAnalyticsResponse;
import in.gov.jci.hrms.service.IntegratedEstablishmentAnalyticsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Release 14: unified, read-only establishment analytics.
 * Permission: POST_MASTER_VIEW at HO or ALL_JCI scope.
 */
@RestController
@RequestMapping("/api/v1/establishment/analytics")
public class IntegratedEstablishmentAnalyticsController {

    private final IntegratedEstablishmentAnalyticsService service;

    public IntegratedEstablishmentAnalyticsController(IntegratedEstablishmentAnalyticsService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
    public EstablishmentAnalyticsResponse analytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
            @RequestParam(required = false, defaultValue = "90") int forecastDays,
            @RequestParam(required = false) Long groupId) {
        return service.analytics(businessDate, forecastDays, groupId);
    }
}
