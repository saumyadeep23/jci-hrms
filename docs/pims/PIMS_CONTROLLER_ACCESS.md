# PIMS controller access inventory

Source snapshot: 4 October 2026. Exact mapping/security annotation lines from relevant controllers. Read mappings with the owning method; service checks, ownership and lifecycle rules are additional. File-level annotations and multiline mappings require consulting source. Recruitment is inventoried as existing code; expansion is out of scope.

## BankAccountChangeRequestAdminController.java

```java
33: @RequestMapping("/api/v1/hr/bank-account/change-requests")
44: @GetMapping
45: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
53: @GetMapping("/{id}")
54: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
60: @PostMapping("/{id}/scrutinize")
61: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_PREPARE')")
68: @PostMapping("/{id}/approve")
69: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
76: @PostMapping("/{id}/reject")
77: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
```

## BankAccountSelfServiceController.java

```java
29: @RequestMapping("/api/v1/ess/bank-account/change-requests")
30: @PreAuthorize("isAuthenticated()")
39: @PostMapping
```

## EmployeeAddressController.java

```java
24: @RequestMapping("/api/v1/employees/{employeeId}/addresses")
35: @GetMapping
36: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
41: @PutMapping
42: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
```

## EmployeeBankAccountController.java

```java
23: @RequestMapping("/api/v1/employees/{employeeId}/bank-accounts")
34: @GetMapping
35: @PreAuthorize("hasAnyRole('HR_ADMIN', 'FINANCE_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
49: @PostMapping
50: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeController.java

```java
44: @RequestMapping({"/api/employees", "/api/v1/employees"})
67: @PostMapping
68: @PreAuthorize("hasRole('HR_ADMIN')")
80: @GetMapping("/next-cpf-ac-no")
81: @PreAuthorize("hasRole('HR_ADMIN')")
86: @GetMapping("/{id}")
87: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #id)")
99: @GetMapping
100: @PreAuthorize("hasAnyRole('HR_ADMIN', 'CPF_ADMIN', 'FINANCE_ADMIN')")
112: @GetMapping("/separated")
113: @PreAuthorize("hasRole('HR_ADMIN')")
121: @GetMapping("/{id}/360")
122: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #id)")
128: @GetMapping("/{id}/service-book")
129: @PreAuthorize("@employeeSecurity.isSelf(authentication, #id) or @rbac.hasPermissionInScope(authentication, 'SERVICE_BOOK_VIEW', #id)")
134: @PostMapping("/{id}/service-book")
135: @PreAuthorize("hasRole('HR_ADMIN')")
142: @PostMapping("/{id}/superannuation/ministry-extension")
143: @PreAuthorize("hasRole('HR_ADMIN')")
148: @GetMapping("/{id}/superannuation/calculation-preview")
149: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #id)")
154: @PutMapping("/{id}")
155: @PreAuthorize("hasRole('HR_ADMIN')")
161: @DeleteMapping("/{id}")
162: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeDependentController.java

```java
24: @RequestMapping("/api/employees/{employeeId}/dependents")
35: @GetMapping
36: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
41: @PostMapping
42: @PreAuthorize("hasRole('HR_ADMIN')")
49: @PutMapping("/{id}")
50: @PreAuthorize("hasRole('HR_ADMIN')")
56: @DeleteMapping("/{id}")
57: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeFamilyController.java

```java
19: @RequestMapping("/api/employees/{employeeId}/family")
30: @GetMapping
31: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
37: @PutMapping
38: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeFamilyNomineeCompositeController.java

```java
19: @RequestMapping("/api/employees/{employeeId}/family-nominees")
30: @GetMapping
31: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
36: @PutMapping
37: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeNomineeController.java

```java
24: @RequestMapping("/api/employees/{employeeId}/nominees")
35: @GetMapping
36: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
41: @PostMapping
42: @PreAuthorize("hasRole('HR_ADMIN')")
49: @PutMapping("/{id}")
50: @PreAuthorize("hasRole('HR_ADMIN')")
56: @DeleteMapping("/{id}")
57: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeOnboardingController.java

```java
40: @RequestMapping({"/api/v1/onboarding", "/api/onboarding"})
41: @PreAuthorize("hasRole('HR_ADMIN')")
50: @PostMapping({"/draft", "/drafts"})
61: @GetMapping("/drafts/{id}")
66: @GetMapping("/drafts")
71: @PostMapping("/drafts/{id}/finalize")
76: @DeleteMapping("/drafts/{id}")
```

## EmployeePastServiceRecordController.java

```java
25: @RequestMapping("/api/employees/{employeeId}/past-service-records")
36: @GetMapping
37: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
42: @PostMapping
43: @PreAuthorize("hasRole('HR_ADMIN')")
52: @PutMapping("/{id}")
53: @PreAuthorize("hasRole('HR_ADMIN')")
60: @DeleteMapping("/{id}")
61: @PreAuthorize("hasRole('HR_ADMIN')")
68: @PostMapping("/{id}/verify")
69: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeQualificationController.java

```java
25: @RequestMapping("/api/employees/{employeeId}/qualifications")
36: @GetMapping
37: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
42: @PostMapping
43: @PreAuthorize("hasRole('HR_ADMIN')")
52: @PutMapping("/{id}")
53: @PreAuthorize("hasRole('HR_ADMIN')")
60: @DeleteMapping("/{id}")
61: @PreAuthorize("hasRole('HR_ADMIN')")
68: @PostMapping("/{id}/verify")
69: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeQuarterAllotmentController.java

```java
22: @RequestMapping("/api/v1/employees/{employeeId}/quarter-allotments")
23: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
32: @GetMapping
37: @PostMapping
38: @PreAuthorize("hasRole('HR_ADMIN')")
46: @PutMapping("/{allotmentId}")
47: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeSocialProfileController.java

```java
19: @RequestMapping("/api/employees/{employeeId}/social-profile")
30: @GetMapping
31: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
37: @PutMapping
38: @PreAuthorize("hasRole('HR_ADMIN')")
```

## EmployeeVehicleAllotmentController.java

```java
23: @RequestMapping("/api/v1/employees/{employeeId}/vehicle-allotments")
24: @PreAuthorize("hasRole('HR_ADMIN') or @employeeSecurity.isSelf(authentication, #employeeId)")
33: @GetMapping
38: @PostMapping
39: @PreAuthorize("hasRole('HR_ADMIN')")
47: @PutMapping("/{id}/surrender")
48: @PreAuthorize("hasRole('HR_ADMIN')")
```

## FamilyNomineeChangeRequestAdminController.java

```java
25: @RequestMapping("/api/v1/hr/family-nominees/change-requests")
36: @GetMapping
37: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
45: @GetMapping("/{id}")
46: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
52: @PostMapping("/{id}/approve")
53: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
60: @PostMapping("/{id}/reject")
61: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
```

## FamilyNomineeSelfServiceController.java

```java
24: @RequestMapping("/api/v1/ess/family-nominees/change-requests")
25: @PreAuthorize("isAuthenticated()")
34: @PostMapping
41: @GetMapping
46: @GetMapping("/{id}")
51: @PostMapping("/{id}/withdraw")
```

## IntegratedEstablishmentAnalyticsController.java

```java
19: @RequestMapping("/api/v1/establishment/analytics")
28: @GetMapping
29: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
```

## PersonalFileConfigurationController.java

```java
11: @RequestMapping("/api/v1/admin/personal-file")
15: @GetMapping("/document-types") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<DocumentTypeView> types(){return service.types();}
16: @PostMapping("/document-types") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView createType(@RequestBody DocumentTypeRequest r){return service.createType(r);}
17: @PutMapping("/document-types/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView updateType(@PathVariable Long id,@RequestBody DocumentTypeRequest r){return service.updateType(id,r);}
18: @PostMapping("/document-types/{id}/active") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_DOCUMENT_TYPE_ADMIN')") public DocumentTypeView activeType(@PathVariable Long id,@RequestParam boolean active,@RequestParam Long version){return service.setTypeActive(id,version,active);}
19: @GetMapping("/retention-policies") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<RetentionView> retention(){return service.retentionPolicies();}
20: @PostMapping("/retention-policies") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView createRetention(@RequestBody RetentionRequest r){return service.createRetention(r);}
21: @PutMapping("/retention-policies/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView updateRetention(@PathVariable Long id,@RequestBody RetentionRequest r){return service.updateRetention(id,r);}
22: @PostMapping("/retention-policies/{id}/active") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_RETENTION_ADMIN')") public RetentionView activeRetention(@PathVariable Long id,@RequestParam boolean active,@RequestParam Long version){return service.setRetentionActive(id,version,active);}
23: @GetMapping("/visibility-rules") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_CONFIG_VIEW')") public List<VisibilityView> visibility(){return service.visibilityRules();}
24: @PostMapping("/visibility-rules") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_VISIBILITY_ADMIN')") public VisibilityView createVisibility(@RequestBody VisibilityRequest r){return service.saveVisibility(null,r);}
25: @PutMapping("/visibility-rules/{id}") @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'PERSONAL_FILE_VISIBILITY_ADMIN')") public VisibilityView updateVisibility(@PathVariable Long id,@RequestBody VisibilityRequest r){return service.saveVisibility(id,r);}
```

## PersonalFileController.java

```java
23: * service against actor + permission + personnel scope + type policy; the @PreAuthorize below is only the first gate.
26: @RequestMapping("/api/v1/employees/{employeeId}/personal-file")
30: @GetMapping @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
32: @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
35: @PostMapping(path="/{documentId}/replacements",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
37: @GetMapping("/{documentId}/versions") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
39: @GetMapping("/{documentId}/preview") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
41: @GetMapping("/{documentId}/download") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VIEW', #employeeId)")
43: @PostMapping("/{documentId}/verify") @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VERIFY', #employeeId)")
45: @PostMapping("/{documentId}/reject") @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_VERIFY', #employeeId)")
```

## PersonalFileGovernanceController.java

```java
12: @RestController @RequestMapping("/api/v1/personal-file-governance")
16: @PostMapping("/holds/document") public ResponseEntity<PersonalFileGovernanceResponse> placeDocumentHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceDocumentHold r,Authentication a){EmployeeDocumentHold h=holds.placeForDocument(r.documentId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
17: @PostMapping("/holds/employee") public ResponseEntity<PersonalFileGovernanceResponse> placeEmployeeHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceEmployeeHold r,Authentication a){EmployeeDocumentHold h=holds.placeForEmployee(r.employeeId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
18: @PostMapping("/holds/document-type") public ResponseEntity<PersonalFileGovernanceResponse> placeTypeHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceDocumentTypeHold r,Authentication a){EmployeeDocumentHold h=holds.placeForDocumentType(r.documentTypeId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
19: @PostMapping("/holds/{holdId}/release") public PersonalFileGovernanceResponse release(@PathVariable Long holdId,@Valid @RequestBody PersonalFileGovernanceRequest.ReleaseHold r,Authentication a){EmployeeDocumentHold h=holds.release(holdId,r.reason(),a);return new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null);}
20: @PostMapping("/documents/{documentId}/dispositions") public ResponseEntity<PersonalFileGovernanceResponse> request(@PathVariable Long documentId,Authentication a){EmployeeDocumentDisposition d=dispositions.request(documentId,a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null));}
21: @PostMapping("/dispositions/{id}/approve") public PersonalFileGovernanceResponse approve(@PathVariable Long id,Authentication a){EmployeeDocumentDisposition d=dispositions.approve(id,a);return new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null);}
22: @PostMapping("/dispositions/{id}/reject") public PersonalFileGovernanceResponse reject(@PathVariable Long id,@Valid @RequestBody PersonalFileGovernanceRequest.RejectDisposition r,Authentication a){EmployeeDocumentDisposition d=dispositions.reject(id,r.reason(),a);return new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null);}
23: @PostMapping("/dispositions/{id}/execute") public PersonalFileGovernanceResponse execute(@PathVariable Long id,@Valid @RequestBody PersonalFileGovernanceRequest.ExecutePurge r,Authentication a){var result=purge.execute(id,r.operationId(),a);return new PersonalFileGovernanceResponse(id,result.outcome().name(),result.operationId());}
```

## PersonalFilePrivacyNoticeController.java

```java
13: @RequestMapping("/api/v1/employees/{employeeId}/personal-file/privacy-notice")
17: @GetMapping @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
19: @PostMapping("/acknowledgements") @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'PERSONAL_FILE_UPLOAD', #employeeId)")
```

## PersonalParticularsChangeRequestAdminController.java

```java
34: @RequestMapping("/api/v1/hr/personal-particulars/change-requests")
35: @PreAuthorize("hasRole('HR_ADMIN')")
44: @GetMapping
53: @GetMapping("/{id}")
58: @PostMapping("/{id}/approve")
64: @PostMapping("/{id}/reject")
```

## PersonalParticularsSelfServiceController.java

```java
33: @RequestMapping("/api/v1/ess/personal-particulars/change-requests")
34: @PreAuthorize("isAuthenticated()")
43: @PostMapping
50: @GetMapping
55: @GetMapping("/{id}")
60: @PostMapping("/{id}/withdraw")
```

## PimsDataVerificationController.java

```java
24: @RequestMapping("/api/v1/pims")
42: @GetMapping("/data-verification/dashboard")
43: @PreAuthorize(VIEW)
48: @GetMapping("/data-verification/worklist")
49: @PreAuthorize(VIEW)
57: @GetMapping("/data-verification/employees/{employeeId}")
58: @PreAuthorize(VIEW)
63: @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/start")
64: @PreAuthorize(PREPARE)
69: @PutMapping("/data-verification/employees/{employeeId}/domains/{domain}/draft")
70: @PreAuthorize(PREPARE)
75: @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/evidence")
76: @PreAuthorize(PREPARE)
81: @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/evidence/{linkId}/unlink")
82: @PreAuthorize(PREPARE)
88: @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/verify")
89: @PreAuthorize(LOCK)
94: @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/issues")
95: @PreAuthorize(PREPARE)
101: @PostMapping("/data-verification/employees/{employeeId}/issues/{issueId}/resolve")
102: @PreAuthorize(PREPARE)
107: @GetMapping("/data-verification/configuration")
108: @PreAuthorize(VIEW)
113: @PutMapping("/data-verification/configuration/{domain}")
114: @PreAuthorize(CONFIG)
121: @GetMapping("/governance/routes")
129: @PostMapping("/ess/discrepancies")
135: @GetMapping("/ess/discrepancies")
```

## PimsReportController.java

```java
38: @RequestMapping("/api/v1/reports/pims")
39: @PreAuthorize("hasRole('HR_ADMIN')")
72: @GetMapping("/cadre-strength")
79: @GetMapping("/superannuation")
85: @GetMapping("/reservation-roster")
90: @GetMapping("/manpower-4tier")
95: @GetMapping("/apar-matrix")
101: @GetMapping("/deputed-staff")
110: @GetMapping("/suspended-staff")
118: @PostMapping("/ad-hoc")
123: @PostMapping("/export")
```

## PostAuthorityConfigurationController.java

```java
48: @RequestMapping("/api/v1/authority-configuration-requests")
59: @PostMapping
60: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
76: @PostMapping("/{id}/submit")
77: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
87: @PostMapping("/{id}/withdraw")
88: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_SUBMIT')")
97: @PostMapping("/{id}/approve")
98: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
108: @PostMapping("/{id}/reject")
109: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
119: @PostMapping("/{id}/return")
120: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_APPROVE')")
130: @GetMapping("/{id}")
131: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
136: @GetMapping
137: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
145: @GetMapping("/by-post/{postId}")
146: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
155: @GetMapping("/configurations/{id}")
156: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
161: @GetMapping("/configurations/history/{postId}")
162: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
167: @GetMapping("/configurations")
168: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
182: @GetMapping("/resolve")
183: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_AUTHORITY_VIEW')")
```

## PostCreationRequestController.java

```java
40: @RequestMapping("/api/v1/post-requests")
50: @PostMapping
51: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
63: @GetMapping
64: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
74: @GetMapping("/{id}")
75: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
81: @PostMapping("/{id}/approve")
82: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE')")
92: @PostMapping("/{id}/reject")
93: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE')")
103: @PostMapping("/{id}/withdraw")
104: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_WITHDRAW')")
```

## PostEstablishmentController.java

```java
27: @RequestMapping("/api/v1/post-establishment")
37: @GetMapping("/roster-register")
38: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
44: @GetMapping("/roster-register/as-of")
45: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
53: @GetMapping("/summary")
54: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
```

## PostGroupCapacityController.java

```java
21: @RequestMapping("/api/v1/post-management/group-capacity")
31: @GetMapping("/groups/{groupId}")
32: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
40: @GetMapping("/posts/{postId}/assignments")
41: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
47: @GetMapping("/unmapped-posts")
48: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
```

## PostHierarchyController.java

```java
22: @RequestMapping("/api/v1/post-management/hierarchy")
40: @GetMapping("/diagnostics")
41: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
53: @GetMapping("/preview/{requestId}")
54: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
```

## PostIncumbencyController.java

```java
18: @RequestMapping("/api/v1/post-incumbency")
27: @GetMapping("/by-post/{postId}")
28: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
33: @GetMapping("/by-employee/{employeeId}")
34: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
```

## PostManagementDashboardController.java

```java
18: @RequestMapping("/api/v1/post-management")
37: @GetMapping("/dashboard")
38: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
```

## PostManagementLookupController.java

```java
28: @RequestMapping("/api/v1/post-management/lookups")
39: @GetMapping("/posts")
50: @GetMapping("/employees")
```

## PostManagementMasterLookupController.java

```java
21: @RequestMapping("/api/v1/post-management/lookups")
34: @GetMapping("/departments")
40: @GetMapping("/designations")
46: @GetMapping("/grade-scales")
52: @GetMapping("/regional-offices")
58: @GetMapping("/dpcs")
```

## PostMasterController.java

```java
48: @RequestMapping("/api/v1/posts")
59: @PostMapping
60: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
66: @GetMapping("/{id}")
67: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
73: @GetMapping
74: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
88: @GetMapping("/vacant")
89: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
95: @GetMapping("/available-for-assignment")
96: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
105: @GetMapping("/summary")
106: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
112: @GetMapping("/by-number")
113: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
119: @GetMapping("/by-business-code")
120: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
126: @GetMapping("/by-legacy-code")
127: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
133: @GetMapping("/{id}/incumbency-history")
134: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')")
145: @PostMapping("/{id}/incumbency")
146: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
157: @PatchMapping("/incumbency/{incumbencyId}/relieve")
158: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
163: @PutMapping("/{id}")
164: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
170: @PatchMapping("/{id}/status")
171: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
176: @DeleteMapping("/{id}")
177: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_MAINTAIN')")
185: @GetMapping("/reports/vacancy")
186: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
192: @GetMapping("/reports/frozen")
193: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
199: @GetMapping("/reports/register")
200: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
206: @GetMapping("/reports/code-history")
207: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
```

## PostMovementController.java

```java
39: @RequestMapping("/api/v1/movement-requests")
50: @PostMapping
51: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
64: @PostMapping("/{id}/submit")
65: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
72: @PostMapping("/{id}/withdraw")
73: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_SUBMIT')")
80: @PostMapping("/{id}/approve")
81: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
88: @PostMapping("/{id}/reject")
89: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
96: @PostMapping("/{id}/cancel")
97: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
104: @PostMapping("/{id}/activate")
105: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_APPROVE')")
112: @GetMapping("/{id}")
113: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
118: @GetMapping
119: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
126: @GetMapping("/by-employee/{employeeId}")
127: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
132: @GetMapping("/by-post/{postId}")
133: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MOVEMENT_VIEW')")
```

## PostReconciliationController.java

```java
49: @RequestMapping("/api/v1/recon-requests")
60: @PostMapping
61: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
74: @PostMapping("/{id}/submit-hold")
75: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
85: @PostMapping("/{id}/approve-hold")
86: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
97: @PostMapping("/{id}/reject-hold")
98: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
109: @PostMapping("/{id}/submit-clearance")
110: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
120: @PostMapping("/{id}/approve-clearance")
121: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
132: @PostMapping("/{id}/reject-clearance")
133: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_APPROVE') and " +
144: @PostMapping("/{id}/withdraw")
145: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_WITHDRAW')")
154: @PostMapping("/{id}/evidence")
155: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_SUBMIT')")
167: @GetMapping("/{id}/evidence")
168: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
175: @GetMapping
176: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
185: @GetMapping("/{id}")
186: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
191: @GetMapping("/by-number")
192: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
197: @GetMapping("/reports/summary")
198: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REPORT_VIEW')")
```

## PostRosterMappingController.java

```java
43: @RequestMapping("/api/v1/roster-mapping-requests")
54: @PostMapping
55: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
68: @PostMapping("/{id}/submit")
69: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
79: @PostMapping("/{id}/withdraw")
80: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_SUBMIT')")
89: @PostMapping("/{id}/approve")
90: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_APPROVE')")
100: @PostMapping("/{id}/reject")
101: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_APPROVE')")
111: @GetMapping("/{id}")
112: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
117: @GetMapping
118: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
125: @GetMapping("/by-post/{postId}")
126: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
135: @GetMapping("/current/{postId}")
136: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
141: @GetMapping("/as-of/{postId}")
142: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
149: @GetMapping("/history/{postId}")
150: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ROSTER_VIEW')")
```

## PostSanctionedStrengthController.java

```java
42: @RequestMapping("/api/v1/post-management/sanctioned-strength")
53: @GetMapping("/groups")
54: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
61: @GetMapping("/groups/{id}")
62: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
67: @GetMapping("/groups/{id}/as-of")
68: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
76: @GetMapping("/requests")
77: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
87: @GetMapping("/requests/{id}")
88: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_VIEW')")
95: @PostMapping("/requests")
96: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
109: @PostMapping("/requests/{id}/approve")
110: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
119: @PostMapping("/requests/{id}/reject")
120: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
129: @PostMapping("/requests/{id}/return")
130: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_APPROVE')")
136: @PostMapping("/requests/{id}/resubmit")
137: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
142: @PostMapping("/requests/{id}/withdraw")
143: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_ESTABLISHMENT_SUBMIT')")
```

## QualificationChangeRequestAdminController.java

```java
25: @RequestMapping("/api/v1/hr/qualifications/change-requests")
36: @GetMapping
37: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
45: @GetMapping("/{id}")
46: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
52: @PostMapping("/{id}/approve")
53: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
60: @PostMapping("/{id}/reject")
61: @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
```

## QualificationSelfServiceController.java

```java
24: @RequestMapping("/api/v1/ess/qualifications/change-requests")
25: @PreAuthorize("isAuthenticated()")
34: @PostMapping
41: @GetMapping
46: @GetMapping("/{id}")
51: @PostMapping("/{id}/withdraw")
```

## RecruitmentController.java

```java
13: @RequestMapping("/api/v1/recruitment")
17: @PostMapping("/requisitions") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_CREATE')")
19: @PostMapping("/requisitions/{id}/submit") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_CREATE')")
21: @PostMapping("/requisitions/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_APPROVE')")
23: @PostMapping("/appointments") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_APPOINTMENT_CREATE')")
25: @PostMapping("/appointments/{id}/join") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_JOIN_EXECUTE')")
27: @GetMapping("/requisitions/{id}/timeline") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_VIEW')")
29: @GetMapping("/preview") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'RECRUITMENT_REQUISITION_VIEW')")
```

## RpCaseController.java

```java
12: @RestController @RequestMapping("/api/v1/post-management/rp-cases")
17: @PostMapping @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
19: @PostMapping("/{id}/freeze") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
21: @PostMapping("/{id}/enlist-candidates") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
23: @PostMapping("/{id}/proceedings") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_RECORD')")
25: @PostMapping("/{id}/scores") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_RECORD')")
27: @PostMapping("/{id}/approve-panel") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_APPROVE')")
29: @PostMapping("/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_APPROVE')")
31: @GetMapping("/{id}") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_VIEW')")
34: @GetMapping("/{id}/drift-report") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_VIEW')")
```

## RpEligibilityController.java

```java
25: @RequestMapping("/api/v1/post-management/rp-eligibility")
35: @GetMapping("/vacancy")
36: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
44: @GetMapping("/employee-preview")
45: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
54: @GetMapping("/candidates")
55: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
```

## RpPromotionOrderController.java

```java
3: @RestController @RequestMapping("/api/v1/post-management/promotion-orders") public class RpPromotionOrderController {
5: @PostMapping @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_CREATE')") public RpPromotionOrder draft(@Valid @RequestBody RpPromotionOrderRequest r,Authentication a){return service.draft(r,a.getName());}
6: @PostMapping("/reserve-draw") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_EXECUTE')") public RpPromotionOrder reserveDraw(@Valid @RequestBody in.gov.jci.hrms.dto.RpReserveDrawRequest r,Authentication a){return service.reserveDraw(r,a.getName());}
7: @PostMapping("/{id}/submit") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_CREATE')") public RpPromotionOrder submit(@PathVariable UUID id,Authentication a){return service.submit(id,a.getName());}
8: @PostMapping("/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_APPROVE')") public RpPromotionOrder approve(@PathVariable UUID id,Authentication a){return service.approve(id,a.getName());}
9: @PostMapping("/{id}/execute") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_EXECUTE')") public RpPromotionOrder execute(@PathVariable UUID id,Authentication a){return orchestrator.execute(id,a.getName());}
10: @PostMapping("/{id}/retry") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_EXECUTE')") public RpPromotionOrder retry(@PathVariable UUID id,Authentication a){return service.retry(id,a.getName());}
11: @PostMapping("/{id}/withdraw") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_CREATE')") public RpPromotionOrder withdraw(@PathVariable UUID id,Authentication a){return service.withdraw(id,a.getName());}
12: @PostMapping("/{id}/cancel") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_APPROVE')") public RpPromotionOrder cancel(@PathVariable UUID id,Authentication a){return service.cancel(id,a.getName());}
13: @GetMapping @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_VIEW')") public java.util.List<RpPromotionOrder> list(){return service.list();}
14: @GetMapping("/{id}") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_VIEW')") public RpPromotionOrder get(@PathVariable UUID id){return service.get(id);}
15: @GetMapping("/{id}/drift-preview") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_VIEW')") public java.util.List<in.gov.jci.hrms.service.RpPostDriftService.Drift> drift(@PathVariable UUID id){return service.previewDrift(id);}
16: @GetMapping("/{id}/diagnostics") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_VIEW')") public java.util.Map<String,Object> diagnostics(@PathVariable UUID id){return service.diagnostics(id);}
17: @GetMapping("/{id}/timeline") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_ORDER_VIEW')") public java.util.List<in.gov.jci.hrms.dto.RpPromotionOrderAuditResponse> timeline(@PathVariable UUID id){return service.timeline(id);}
```

## RpRuleSetController.java

```java
44: @RequestMapping("/api/v1/post-management/rp-rules")
55: @GetMapping("/rule-sets")
56: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
63: @GetMapping("/rule-sets/{id}")
64: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
71: @GetMapping("/requests")
72: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
81: @GetMapping("/requests/{id}")
82: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
89: @PostMapping("/requests")
90: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
103: @PostMapping("/requests/{id}/approve")
104: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
113: @PostMapping("/requests/{id}/reject")
114: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
123: @PostMapping("/requests/{id}/return")
124: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_APPROVE')")
135: @PostMapping("/requests/{id}/resubmit")
136: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
143: @PostMapping("/requests/{id}/withdraw")
144: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_SUBMIT')")
158: @GetMapping("/preview")
159: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
```

## SeniorityRegisterController.java

```java
18: @RequestMapping("/api/v1/seniority-registers")
28: @PostMapping
30: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PREPARE')")
35: @GetMapping
36: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
39: @GetMapping("/{id}")
40: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
43: @PostMapping("/{id}/entries")
44: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PREPARE')")
49: @PostMapping("/{id}/publish-provisional")
50: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_PUBLISH_PROVISIONAL')")
57: @GetMapping("/{id}/entries")
58: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
63: @PostMapping("/{id}/entries/{entryId}/representations")
64: @PreAuthorize("isAuthenticated()")
72: @PostMapping("/{id}/representations/{repId}/decide")
73: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
79: @PostMapping("/{id}/close-representations")
80: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
85: @PostMapping("/{id}/final-approve")
86: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_FINAL_APPROVE')")
93: @PostMapping("/{id}/publish-final")
94: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_DECIDE_REPRESENTATION')")
101: @PostMapping("/{id}/extend-deadline")
102: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_EXTEND')")
108: @GetMapping("/{id}/representations")
109: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
112: @GetMapping("/{id}/audit")
113: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'SENIORITY_VIEW')")
```

## ServiceBookController.java

```java
16: @RequestMapping("/api/service-book")
31: @GetMapping("/{employeeId}/timeline")
32: @PreAuthorize("@employeeSecurity.isSelf(authentication, #employeeId) or @rbac.hasPermissionInScope(authentication, 'SERVICE_BOOK_VIEW', #employeeId)")
37: @GetMapping("/{employeeId}/station-leave-log")
38: @PreAuthorize("@employeeLogSec.canView(authentication, #employeeId)")
```

## WorkforcePlanningController.java

```java
3: @RestController @RequestMapping("/api/v1/workforce-planning") public class WorkforcePlanningController { private final WorkforcePlanningService service; public WorkforcePlanningController(WorkforcePlanningService s){service=s;} @GetMapping("/position") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')") public WorkforcePlanningResponse position(@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate businessDate){return service.position(businessDate);} @GetMapping("/forecast") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_MASTER_VIEW')") public in.gov.jci.hrms.dto.WorkforceForecastResponse forecast(@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to){return service.forecast(from,to);} }
```

## WorkforcePlanningExceptionController.java

```java
3: @RestController @RequestMapping("/api/v1/workforce-planning/exceptions") public class WorkforcePlanningExceptionController { private final WorkforcePlanningExceptionRepository repo; private final WorkforcePlanningExceptionAuditRepository audit; public WorkforcePlanningExceptionController(WorkforcePlanningExceptionRepository r,WorkforcePlanningExceptionAuditRepository a){repo=r;audit=a;} record Create(@NotBlank String findingReference,@NotBlank String reason,@NotBlank String evidenceReference){} record Decision(@NotBlank String remarks){} record Timeline(Long id,String action,String actor,String actorRole,java.time.Instant occurredAt,String beforeSnapshot,String afterSnapshot){}
5: @PostMapping @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_SUBMIT')") public ResponseEntity<WorkforcePlanningException> create(@RequestBody Create x,Authentication a){var e=new WorkforcePlanningException("WPE-"+UUID.randomUUID(),x.findingReference(),x.reason(),x.evidenceReference(),a.getName());return ResponseEntity.status(HttpStatus.CREATED).body(save(e,"CREATED",a.getName(),""));}
6: @PutMapping("/{id}") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_SUBMIT')") public WorkforcePlanningException edit(@PathVariable Long id,@RequestBody Create b,Authentication a){var x=repo.findById(id).orElseThrow();var before=x.snapshot();x.edit(a.getName(),b.findingReference(),b.reason(),b.evidenceReference());return save(x,"EDITED",a.getName(),before);}
7: @PostMapping("/{id}/submit") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_SUBMIT')") public WorkforcePlanningException submit(@PathVariable Long id,Authentication a){var x=repo.findById(id).orElseThrow();var before=x.snapshot();x.submit(a.getName());return save(x,"SUBMITTED",a.getName(),before);}
8: @PostMapping("/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_APPROVE')") public WorkforcePlanningException approve(@PathVariable Long id,@RequestBody Decision d,Authentication a){var x=repo.findById(id).orElseThrow();var before=x.snapshot();x.decide("APPROVED",a.getName(),d.remarks());return save(x,"APPROVED",a.getName(),before);}
9: @PostMapping("/{id}/return") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_APPROVE')") public WorkforcePlanningException returned(@PathVariable Long id,@RequestBody Decision d,Authentication a){var x=repo.findById(id).orElseThrow();var before=x.snapshot();x.decide("RETURNED",a.getName(),d.remarks());return save(x,"RETURNED",a.getName(),before);}
10: @PostMapping("/{id}/reject") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_EXCEPTION_APPROVE')") public WorkforcePlanningException reject(@PathVariable Long id,@RequestBody Decision d,Authentication a){var x=repo.findById(id).orElseThrow();var before=x.snapshot();x.decide("REJECTED",a.getName(),d.remarks());return save(x,"REJECTED",a.getName(),before);}
11: @GetMapping("/{id}/timeline") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_PLANNING_VIEW')") public List<Timeline> timeline(@PathVariable Long id){return audit.findByException_IdOrderByOccurredAtAsc(id).stream().map(x->new Timeline(x.getId(),x.getAction(),x.getActor(),x.getActorRole(),x.getOccurredAt(),x.getBeforeSnapshot(),x.getAfterSnapshot())).toList();}}
```

## WorkforceSeparationController.java

```java
16: @RequestMapping("/api/v1/workforce-separations")
25: @GetMapping("/{id}")
26: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_VIEW')")
31: @GetMapping("/{id}/audit")
32: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_VIEW')")
37: @PostMapping
38: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
44: @PostMapping("/{id}/submit")
45: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
50: @PostMapping("/{id}/approve")
51: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
56: @PostMapping("/{id}/effect")
57: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
62: @PostMapping("/{id}/withdraw")
63: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_SUBMIT')")
68: @PostMapping("/{id}/reject")
69: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
74: @PostMapping("/{id}/cancel")
75: @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'WORKFORCE_SEPARATION_APPROVE')")
```

