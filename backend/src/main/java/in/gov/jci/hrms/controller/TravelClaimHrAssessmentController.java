package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimHrAssessment;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TravelClaimHrAssessmentService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/travel-claims/hr/claims/{id}/hr-assessment")
public class TravelClaimHrAssessmentController {
    private final TravelClaimHrAssessmentService assessments;
    public TravelClaimHrAssessmentController(TravelClaimHrAssessmentService assessments) {this.assessments=assessments;}

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW') or @rbac.hasPermission(authentication, 'TRAVEL_CLAIM_FINANCE_VIEW')")
    public TravelClaimHrAssessment get(@PathVariable Long id) {return assessments.get(id);}

    @PostMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD') or @rbac.hasPermission(authentication, 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM') or @rbac.hasPermission(authentication, 'TRAVEL_CLAIM_FORWARD_TO_FINANCE')")
    public TravelClaimHrAssessment save(@PathVariable Long id, @RequestBody TravelClaimHrAssessment.Request request, Authentication auth) {
        return assessments.save(id,SecurityUtils.currentEmployeeId(auth),request);
    }
}
