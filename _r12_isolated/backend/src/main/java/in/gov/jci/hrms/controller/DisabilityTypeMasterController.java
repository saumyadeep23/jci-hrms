package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.DisabilityTypeOptionResponse;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * PIMS Personal Particulars Phase 2 (V127): Disability Type dropdown source -
 * deliberately open to any authenticated user, same rationale as
 * ReligionMasterController (read-only, non-sensitive lookup of category
 * NAMES only - no employee data; frontend must not hard-code this list -
 * Spec Section 83/89).
 */
@RestController
@RequestMapping("/api/v1/master/disability-types")
@PreAuthorize("isAuthenticated()")
public class DisabilityTypeMasterController {

    private final DisabilityTypeMasterRepository disabilityTypeMasterRepository;

    public DisabilityTypeMasterController(DisabilityTypeMasterRepository disabilityTypeMasterRepository) {
        this.disabilityTypeMasterRepository = disabilityTypeMasterRepository;
    }

    @GetMapping
    public List<DisabilityTypeOptionResponse> list() {
        // Only the current (active) types are selectable; retired categories stay in the table for historical records.
        return disabilityTypeMasterRepository.findByActiveTrueOrderByIdAsc().stream()
                .map(DisabilityTypeOptionResponse::from)
                .toList();
    }
}
