package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.service.*;
import in.gov.jci.hrms.service.SecurityAdmissionSource;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Safe browser contract: notice text plus an opaque, server-created single-use acknowledgement id. */
@RestController
@RequestMapping("/api/v1/employees/{employeeId}/personal-file/privacy-notice")
public class PersonalFilePrivacyNoticeController {
 private final PersonalFilePrivacyNoticeService privacy;
 public PersonalFilePrivacyNoticeController(PersonalFilePrivacyNoticeService privacy) { this.privacy=privacy; }
 @GetMapping @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
 public PersonalFilePrivacyNoticeResponse active(@PathVariable Long employeeId) { return privacy.active(); }
 @PostMapping("/acknowledgements") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
 public ResponseEntity<PersonalFilePrivacyAcknowledgementResponse> acknowledge(@PathVariable Long employeeId,@RequestParam SecurityAdmissionSource source,Authentication a) { return ResponseEntity.status(HttpStatus.CREATED).body(privacy.acknowledge(a,employeeId,source)); }
}
