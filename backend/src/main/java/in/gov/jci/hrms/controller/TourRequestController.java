package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TourRequestRequest;
import in.gov.jci.hrms.dto.TourRequestResponse;
import in.gov.jci.hrms.service.TourRequestService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/reimbursements/tours")
@PreAuthorize("isAuthenticated()")
public class TourRequestController {

    private final TourRequestService tourRequestService;
    private final in.gov.jci.hrms.service.TourWorkflowService workflow;

    public TourRequestController(TourRequestService tourRequestService, in.gov.jci.hrms.service.TourWorkflowService workflow) {
        this.tourRequestService = tourRequestService;
        this.workflow = workflow;
    }

    @PostMapping
    public ResponseEntity<TourRequestResponse> create(@Valid @RequestBody TourRequestRequest request, org.springframework.security.core.Authentication authentication) {
        if (!java.util.Objects.equals(request.employeeId(), in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(authentication))) throw new org.springframework.security.access.AccessDeniedException("Tour owner does not match current employee");
        TourRequestResponse created = tourRequestService.create(request);
        return ResponseEntity.created(URI.create("/api/reimbursements/tours/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public TourRequestResponse getById(@PathVariable Long id, org.springframework.security.core.Authentication authentication) {
        workflow.get(id, in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(authentication));
        return tourRequestService.getById(id);
    }

    @GetMapping
    public Page<TourRequestResponse> list(Pageable pageable, org.springframework.security.core.Authentication authentication) {
        return tourRequestService.listMine(pageable, in.gov.jci.hrms.security.SecurityUtils.currentEmployeeId(authentication));
    }
}
