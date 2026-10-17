package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ReligionOptionResponse;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * PIMS Personal Particulars enhancement (V126): Religion dropdown source -
 * deliberately open to any authenticated user, same rationale as
 * MasterStateController (read-only, non-sensitive lookup; frontend must not
 * hard-code this list - Spec Section 4/16).
 */
@RestController
@RequestMapping("/api/v1/master/religions")
@PreAuthorize("isAuthenticated()")
public class ReligionMasterController {

    private final ReligionMasterRepository religionMasterRepository;

    public ReligionMasterController(ReligionMasterRepository religionMasterRepository) {
        this.religionMasterRepository = religionMasterRepository;
    }

    @GetMapping
    public List<ReligionOptionResponse> list() {
        return religionMasterRepository.findByActiveTrueOrderByLabelAsc().stream()
                .map(ReligionOptionResponse::from)
                .toList();
    }
}
