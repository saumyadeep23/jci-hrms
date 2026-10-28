package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BirthdayWallResponse;
import in.gov.jci.hrms.service.BirthdayWallService;
import org.springframework.web.bind.annotation.*;

/** Available to signed-in staff; does not disclose birth year or other employee details. */
@RestController
@RequestMapping("/api/dashboard/birthdays")
public class BirthdayWallController {
    private final BirthdayWallService service;
    public BirthdayWallController(BirthdayWallService service) { this.service = service; }
    @GetMapping
    public BirthdayWallResponse get() { return service.get(); }
}
