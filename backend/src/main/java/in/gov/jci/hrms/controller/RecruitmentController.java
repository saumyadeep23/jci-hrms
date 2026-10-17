package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.RecruitmentService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

/** Release 10 recruitment workflow. Joining delegates exclusively to POST-07. */
@RestController
@RequestMapping("/api/v1/recruitment")
public class RecruitmentController {
 private final RecruitmentService service;
 public RecruitmentController(RecruitmentService service) { this.service=service; }
 @PostMapping("/requisitions") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_CREATE')")
 public Map<String,Object> create(@RequestBody Map<String,Object> body, Authentication a) { return service.create(body, SecurityUtils.currentUsername(a)); }
 @PostMapping("/requisitions/{id}/submit") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_CREATE')")
 public Map<String,Object> submit(@PathVariable UUID id, Authentication a) { return service.submit(id, SecurityUtils.currentUsername(a)); }
 @PostMapping("/requisitions/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_APPROVE')")
 public Map<String,Object> approve(@PathVariable UUID id, @RequestBody(required=false) Map<String,Object> body, Authentication a) { return service.approve(id, body==null?Map.of():body, SecurityUtils.currentUsername(a)); }
 @PostMapping("/appointments") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_APPOINTMENT_CREATE')")
 public Map<String,Object> appoint(@RequestBody Map<String,Object> body, Authentication a) { return service.appoint(body, SecurityUtils.currentUsername(a)); }
 @PostMapping("/appointments/{id}/join") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_JOIN_EXECUTE')")
 public Map<String,Object> join(@PathVariable UUID id, @RequestParam String idempotencyKey, Authentication a) { return service.join(id,idempotencyKey,SecurityUtils.currentUsername(a)); }
 @GetMapping("/requisitions/{id}/timeline") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_VIEW')")
 public Object timeline(@PathVariable UUID id) { return service.timeline(id); }
 @GetMapping("/preview") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_VIEW')")
 public Map<String,Object> preview(@RequestParam(required=false) Long postId,@RequestParam(required=false) Long groupId,@RequestParam String businessDate) { return service.preview(postId,groupId,businessDate); }
}
