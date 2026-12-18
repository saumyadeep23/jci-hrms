package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.service.TravelClassMasterService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/master/travel-classes")
@PreAuthorize("isAuthenticated()")
public class TravelClassMasterController {
    private final TravelClassMasterService service;
    public TravelClassMasterController(TravelClassMasterService service) { this.service = service; }
    @GetMapping public List<TravelClassMasterService.Option> list() { return service.list(); }
}
