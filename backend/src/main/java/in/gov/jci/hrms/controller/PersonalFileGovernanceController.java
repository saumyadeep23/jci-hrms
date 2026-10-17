package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.service.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Narrow V138 governance surface. It intentionally has no generic delete endpoint. */
@RestController @RequestMapping("/api/v1/personal-file-governance")
public class PersonalFileGovernanceController {
 private final PersonalFileHoldService holds; private final PersonalFileDispositionService dispositions; private final PersonalFilePurgeOrchestrator purge;
 public PersonalFileGovernanceController(PersonalFileHoldService holds,PersonalFileDispositionService dispositions,PersonalFilePurgeOrchestrator purge){this.holds=holds;this.dispositions=dispositions;this.purge=purge;}
 @PostMapping("/holds/document") public ResponseEntity<PersonalFileGovernanceResponse> placeDocumentHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceDocumentHold r,Authentication a){EmployeeDocumentHold h=holds.placeForDocument(r.documentId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
 @PostMapping("/holds/employee") public ResponseEntity<PersonalFileGovernanceResponse> placeEmployeeHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceEmployeeHold r,Authentication a){EmployeeDocumentHold h=holds.placeForEmployee(r.employeeId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
 @PostMapping("/holds/document-type") public ResponseEntity<PersonalFileGovernanceResponse> placeTypeHold(@Valid @RequestBody PersonalFileGovernanceRequest.PlaceDocumentTypeHold r,Authentication a){EmployeeDocumentHold h=holds.placeForDocumentType(r.documentTypeId(),r.basis(),r.reason(),r.expiresAt(),a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null));}
 @PostMapping("/holds/{holdId}/release") public PersonalFileGovernanceResponse release(@PathVariable Long holdId,@Valid @RequestBody PersonalFileGovernanceRequest.ReleaseHold r,Authentication a){EmployeeDocumentHold h=holds.release(holdId,r.reason(),a);return new PersonalFileGovernanceResponse(h.getId(),h.getStatus().name(),null);}
 @PostMapping("/documents/{documentId}/dispositions") public ResponseEntity<PersonalFileGovernanceResponse> request(@PathVariable Long documentId,Authentication a){EmployeeDocumentDisposition d=dispositions.request(documentId,a);return ResponseEntity.status(201).body(new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null));}
 @PostMapping("/dispositions/{id}/approve") public PersonalFileGovernanceResponse approve(@PathVariable Long id,Authentication a){EmployeeDocumentDisposition d=dispositions.approve(id,a);return new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null);}
 @PostMapping("/dispositions/{id}/reject") public PersonalFileGovernanceResponse reject(@PathVariable Long id,@Valid @RequestBody PersonalFileGovernanceRequest.RejectDisposition r,Authentication a){EmployeeDocumentDisposition d=dispositions.reject(id,r.reason(),a);return new PersonalFileGovernanceResponse(d.getId(),d.getStatus().name(),null);}
 @PostMapping("/dispositions/{id}/execute") public PersonalFileGovernanceResponse execute(@PathVariable Long id,@Valid @RequestBody PersonalFileGovernanceRequest.ExecutePurge r,Authentication a){var result=purge.execute(id,r.operationId(),a);return new PersonalFileGovernanceResponse(id,result.outcome().name(),result.operationId());}
}
