package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.RoleCatalogueItemResponse;
import in.gov.jci.hrms.dto.UserAccessResponse;
import in.gov.jci.hrms.security.auth.RbacReadModelService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("@rbac.hasPermission(authentication, 'USER_VIEW')")
public class AdminRbacReadController {
    private final RbacReadModelService service;
    public AdminRbacReadController(RbacReadModelService service) { this.service = service; }
    @GetMapping("/roles") public List<RoleCatalogueItemResponse> roles() { return service.catalogue(); }
    @GetMapping("/users/{userId}/access") public UserAccessResponse access(@PathVariable Long userId) { return service.access(userId); }
}
