package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.HistoricalHalfDayRhAuditResponse;
import in.gov.jci.hrms.service.HistoricalRhAuditService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/leave-audit")
@PreAuthorize("hasRole('HR_ADMIN') or hasRole('SUPER_ADMIN')")
public class HistoricalRhAuditController {
    private final HistoricalRhAuditService service;
    public HistoricalRhAuditController(HistoricalRhAuditService service) { this.service = service; }

    @GetMapping("/half-day-rh")
    public List<HistoricalHalfDayRhAuditResponse> halfDayRh() { return service.audit(); }
}
