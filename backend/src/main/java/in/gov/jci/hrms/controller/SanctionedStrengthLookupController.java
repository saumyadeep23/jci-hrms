package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostMasterDataOption;
import in.gov.jci.hrms.dto.SanctionedStrengthDesignationOption;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.service.PostManagementMasterLookupService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Minimal read-only choices; no master-data administration permission is granted. */
@RestController
@RequestMapping("/api/v1/post-management/sanctioned-strength/lookups")
public class SanctionedStrengthLookupController {
    private final PostManagementMasterLookupService service;
    private final GradeScaleMasterRepository grades;
    public SanctionedStrengthLookupController(PostManagementMasterLookupService service, GradeScaleMasterRepository grades) {
        this.service = service;
        this.grades = grades;
    }
    public record GradeOption(Long id, String label, String cadre) {}
    public record Choices(List<PostMasterDataOption> departments, List<SanctionedStrengthDesignationOption> designations,
                          List<PostMasterDataOption> regionalOffices, List<PostMasterDataOption> dpcs,
                          List<GradeOption> gradeScales) {}
    @GetMapping
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
    public Choices choices() {
        return new Choices(service.departments(), service.sanctionedStrengthDesignations(), service.regionalOffices(), service.dpcs(),
            grades.findAllByOrderByHierarchyLevelAsc().stream().filter(g -> g.isActive())
                .map(g -> new GradeOption(g.getId(), g.getScaleCode() + " — " + g.idaScaleLabel(), g.getCadre().name())).toList());
    }
}
