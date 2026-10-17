package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EstablishmentSummaryResponse;
import in.gov.jci.hrms.dto.RosterMappingResponse;
import in.gov.jci.hrms.service.PostRosterMappingService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * POST-06 Establishment reports — roster register (current and as-of) and
 * DoPT category establishment strength summary.
 *
 * <p>All endpoints require POST_ROSTER_VIEW with HO/ALL_JCI scope.
 * HR_ADMIN_EST and HR_MAKER_EST have no access.
 * Export is not offered here; requests for data export go through
 * authorised backend endpoints on the reporting pipeline.
 */
@RestController
@RequestMapping("/api/v1/post-establishment")
public class PostEstablishmentController {

    private final PostRosterMappingService service;

    public PostEstablishmentController(PostRosterMappingService service) {
        this.service = service;
    }

    /** Current DoPT roster register — one row per post with an open-ended mapping. */
    @GetMapping("/roster-register")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public Page<RosterMappingResponse> currentRegister(Pageable pageable) {
        return service.getCurrentRegister(pageable);
    }

    /** DoPT roster register as of a historical date. */
    @GetMapping("/roster-register/as-of")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public Page<RosterMappingResponse> registerAsOf(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            Pageable pageable) {
        return service.getRegisterAsOf(asOf, pageable);
    }

    /** Establishment strength breakdown by DoPT reservation category. */
    @GetMapping("/summary")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
    public EstablishmentSummaryResponse summary() {
        return service.getEstablishmentSummary();
    }
}
