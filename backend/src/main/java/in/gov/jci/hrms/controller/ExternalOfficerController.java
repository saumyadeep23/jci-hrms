package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.ExternalOfficerRequest;
import in.gov.jci.hrms.service.ExternalOfficerService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/onboarding/external-officers")
@PreAuthorize("hasAnyRole('HR_ADMIN','HR_ADMIN_PERS')")
public class ExternalOfficerController {
    private final ExternalOfficerService service;
    public ExternalOfficerController(ExternalOfficerService service) { this.service=service; }
    @GetMapping public List<ExternalOfficerService.View> list() { return service.list(); }
    @PostMapping public ExternalOfficerService.View create(@Valid @RequestBody ExternalOfficerRequest request,Authentication auth) {
        return service.create(request,auth.getName());
    }
    @PostMapping("/{id}/close") public ExternalOfficerService.View close(@PathVariable Long id,@RequestBody ExternalOfficerService.Closure request,Authentication auth) {
        return service.close(id,request,auth.getName());
    }
    @PostMapping("/{id}/renew") public ExternalOfficerService.View renew(@PathVariable Long id,@Valid @RequestBody ExternalOfficerService.Renewal request,Authentication auth) {
        return service.renew(id,request,auth.getName());
    }
}
