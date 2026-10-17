package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LanguageOptionResponse;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * PIMS Personal Particulars enhancement (V126): Mother Language dropdown
 * source (the 22 Eighth Schedule languages) - deliberately open to any
 * authenticated user, same rationale as MasterStateController. Frontend must
 * not hard-code this list (Spec Section 16/18).
 */
@RestController
@RequestMapping("/api/v1/master/languages")
@PreAuthorize("isAuthenticated()")
public class LanguageMasterController {

    private final LanguageMasterRepository languageMasterRepository;

    public LanguageMasterController(LanguageMasterRepository languageMasterRepository) {
        this.languageMasterRepository = languageMasterRepository;
    }

    @GetMapping
    public List<LanguageOptionResponse> list() {
        return languageMasterRepository.findByActiveTrueOrderByLabelAsc().stream()
                .map(LanguageOptionResponse::from)
                .toList();
    }
}
