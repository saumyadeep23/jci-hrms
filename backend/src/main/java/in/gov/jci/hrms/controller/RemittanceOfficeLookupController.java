package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

/** Finance's preparation choices use its own permission and live organizational scope. */
@RestController
@RequestMapping("/api/v1/remittance/lookups")
public class RemittanceOfficeLookupController {
    private final RbacSecurity rbac;
    private final RegionalOfficeRepository offices;

    public RemittanceOfficeLookupController(RbacSecurity rbac, RegionalOfficeRepository offices) {
        this.rbac = rbac;
        this.offices = offices;
    }

    public record OfficeOption(Long id, String label) {}
    public record OfficeChoices(boolean allJci, List<OfficeOption> offices) {}

    @GetMapping("/offices")
    @PreAuthorize("@rbac.hasPermission(authentication, 'REMITTANCE_PREPARE')")
    public OfficeChoices offices(Authentication authentication) {
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.REMITTANCE_PREPARE);
        if (access instanceof ScopedAccess.None) return new OfficeChoices(false, List.of());
        return new OfficeChoices(access instanceof ScopedAccess.AllJci, offices.findAll().stream()
                .filter(o -> o.isActive())
                .filter(o -> access instanceof ScopedAccess.AllJci
                        || access instanceof ScopedAccess.Offices scoped && scoped.officeIds().contains(o.getId()))
                .map(o -> new OfficeOption(o.getId(), o.getName()))
                .sorted(Comparator.comparing(OfficeOption::label))
                .toList());
    }
}
