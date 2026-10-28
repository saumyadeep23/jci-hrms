package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/attendance/office-concessions")
public class OfficeAttendanceConcessionController {
 private final OfficeAttendanceConcessionService service; private final OfficeAttendanceConcessionRecalculationService recalculation;
 public OfficeAttendanceConcessionController(OfficeAttendanceConcessionService s,OfficeAttendanceConcessionRecalculationService r){service=s;recalculation=r;}
 @GetMapping @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')")
 public List<OfficeAttendanceConcessionResponse> list(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){return service.list(date);}
 @GetMapping("/{id}/email-deliveries") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')")
 public List<Map<String,Object>> emailDeliveries(@PathVariable Long id){return service.emailDeliveries(id);}
 @PostMapping @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')")
 public OfficeAttendanceConcessionResponse create(@Valid @RequestBody OfficeAttendanceConcessionRequest request,Authentication authentication){return service.create(request, SecurityUtils.currentEmployeeId(authentication));}
 @PostMapping("/{id}/approve") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')")
 public Map<String,Object> approve(@PathVariable Long id,Authentication authentication){OfficeAttendanceConcessionResponse c=service.approve(id,SecurityUtils.currentEmployeeId(authentication));int recalculated=recalculation.recalculate(id);return Map.of("concession",c,"recalculatedEmployees",recalculated);}
 @PostMapping("/{id}/retry-email-failures") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')")
 public Map<String,Integer> retryEmailFailures(@PathVariable Long id){return Map.of("retried",service.retryFailedDeliveries(id));}
}
