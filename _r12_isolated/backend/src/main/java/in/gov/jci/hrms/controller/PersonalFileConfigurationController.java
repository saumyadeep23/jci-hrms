package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PersonalFileConfigurationDtos.*;
import in.gov.jci.hrms.service.PersonalFileConfigurationService;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** System configuration only: none of these routes expose employee-file metadata or binary content. */
@RestController
@RequestMapping("/api/v1/admin/personal-file")
public class PersonalFileConfigurationController {
 private final PersonalFileConfigurationService service;
 public PersonalFileConfigurationController(PersonalFileConfigurationService service){this.service=service;}
 @GetMapping("/document-types") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<DocumentTypeView> types(){return service.types();}
 @PostMapping("/document-types") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView createType(@RequestBody DocumentTypeRequest r){return service.createType(r);}
 @PutMapping("/document-types/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView updateType(@PathVariable Long id,@RequestBody DocumentTypeRequest r){return service.updateType(id,r);}
 @PostMapping("/document-types/{id}/active") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView activeType(@PathVariable Long id,@RequestParam boolean active,@RequestParam Long version){return service.setTypeActive(id,version,active);}
 @GetMapping("/retention-policies") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<RetentionView> retention(){return service.retentionPolicies();}
 @PostMapping("/retention-policies") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView createRetention(@RequestBody RetentionRequest r){return service.createRetention(r);}
 @PutMapping("/retention-policies/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView updateRetention(@PathVariable Long id,@RequestBody RetentionRequest r){return service.updateRetention(id,r);}
 @PostMapping("/retention-policies/{id}/active") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView activeRetention(@PathVariable Long id,@RequestParam boolean active,@RequestParam Long version){return service.setRetentionActive(id,version,active);}
 @GetMapping("/visibility-rules") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<VisibilityView> visibility(){return service.visibilityRules();}
 @PostMapping("/visibility-rules") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_VISIBILITY_ADMIN')") public VisibilityView createVisibility(@RequestBody VisibilityRequest r){return service.saveVisibility(null,r);}
 @PutMapping("/visibility-rules/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_VISIBILITY_ADMIN')") public VisibilityView updateVisibility(@PathVariable Long id,@RequestBody VisibilityRequest r){return service.saveVisibility(id,r);}
}
