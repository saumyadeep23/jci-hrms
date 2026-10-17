package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PostGradeScaleOption;
import in.gov.jci.hrms.dto.PostMasterDataOption;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.PostManagementMasterLookupService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * AG-01: read-only master-data choices for the Post Management request forms, available to a holder of
 * {@code POST_REQUEST_SUBMIT} (HO/ALL_JCI scope) - the maker role (HR_ADMIN_PERS) - without granting anything on the
 * master-data administration endpoints, which remain HR_ADMIN-only. Only the fields a form dropdown needs are returned.
 */
@RestController
@RequestMapping("/api/v1/post-management/lookups")
public class PostManagementMasterLookupController {

    static final String REQUIRED_PERMISSION = "POST_REQUEST_SUBMIT";

    private final PostManagementMasterLookupService service;
    private final RbacSecurity rbac;

    public PostManagementMasterLookupController(PostManagementMasterLookupService service, RbacSecurity rbac) {
        this.service = service;
        this.rbac = rbac;
    }

    @GetMapping("/departments")
    public List<PostMasterDataOption> departments(Authentication authentication) {
        requireMaker(authentication);
        return service.departments();
    }

    @GetMapping("/designations")
    public List<PostMasterDataOption> designations(Authentication authentication) {
        requireMaker(authentication);
        return service.designations();
    }

    @GetMapping("/grade-scales")
    public List<PostGradeScaleOption> gradeScales(Authentication authentication) {
        requireMaker(authentication);
        return service.gradeScales();
    }

    @GetMapping("/regional-offices")
    public List<PostMasterDataOption> regionalOffices(Authentication authentication) {
        requireMaker(authentication);
        return service.regionalOffices();
    }

    @GetMapping("/dpcs")
    public List<PostMasterDataOption> dpcs(Authentication authentication) {
        requireMaker(authentication);
        return service.dpcs();
    }

    private void requireMaker(Authentication authentication) {
        if (!rbac.hasPostManagementPermission(authentication, REQUIRED_PERMISSION)) {
            throw new AccessDeniedException("Missing " + REQUIRED_PERMISSION);
        }
    }
}
