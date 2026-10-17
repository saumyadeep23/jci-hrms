package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;
import java.time.LocalDate;

/** Produces immutable V138 retention evidence. It has no storage dependency by design. */
@Service
public class PersonalFileRetentionEvaluationService {
 private final EmployeeDocumentRepository documents; private final RetentionPolicyRevisionRepository revisions;
 private final EmployeeDocumentRetentionApplicationRepository applications; private final RetentionCalculator calculator;
 public PersonalFileRetentionEvaluationService(EmployeeDocumentRepository documents, RetentionPolicyRevisionRepository revisions, EmployeeDocumentRetentionApplicationRepository applications, RetentionCalculator calculator) {this.documents=documents;this.revisions=revisions;this.applications=applications;this.calculator=calculator;}
 @Transactional
 public EmployeeDocumentRetentionApplication evaluate(Long documentId, LocalDate today) {
  EmployeeDocument document=documents.findById(documentId).orElseThrow(()->new IllegalArgumentException("Document not found"));
  if(document.getDocumentType()==null || document.getDocumentType().getRetentionPolicy()==null) return configurationException(document, today);
  RetentionPolicy policy=document.getDocumentType().getRetentionPolicy();
  RetentionPolicyRevision revision=revisions.findApplicable(policy.getId(), today).orElseGet(()->snapshot(policy));
  RetentionCalculation calculation=calculateBasis(document, revision, today);
  return applications.findByDocumentIdAndPolicyRevisionId(documentId, revision.getId()).orElseGet(()->applications.save(new EmployeeDocumentRetentionApplication(document, revision, calculation.retentionStartDate(), calculation.retentionUntil(), status(calculation))));
 }
 private EmployeeDocumentRetentionApplication configurationException(EmployeeDocument document, LocalDate today) {
  // V138 requires a revision FK, so absence of a policy cannot create an invalid evidence row.
  throw new IllegalStateException("No retention policy is configured for the document type");
 }
 private RetentionPolicyRevision snapshot(RetentionPolicy p) {
  Long number=revisions.findTopByRetentionPolicyIdOrderByRevisionNumberDesc(p.getId()).map(r->r.getRevisionNumber()+1).orElse(1L);
  LocalDate from=p.getEffectiveFrom()==null?LocalDate.now():p.getEffectiveFrom();
  return revisions.save(new RetentionPolicyRevision(p,number,from,p.getEffectiveTo(),p.getRetentionMode(),p.getRetentionPeriod(),p.getRetentionUnit(),p.getRetentionBasis()));
 }
 private RetentionCalculation calculateBasis(EmployeeDocument d, RetentionPolicyRevision r, LocalDate today) {
  if(r.getRetentionMode()==null || r.getRetentionBasis()==null) return new RetentionCalculation(null,null,"CONFIGURATION_EXCEPTION");
  return calculator.calculate(r.getRetentionMode(),r.getRetentionBasis(),r.getRetentionPeriod(),r.getRetentionUnit(),d.getUploadedAt()==null?null:d.getUploadedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate(),d.getDocumentDate(),d.getEffectiveDate(),null,d.getExpiryDate(),d.getSupersededAt()==null?null:d.getSupersededAt().atZone(java.time.ZoneOffset.UTC).toLocalDate(),false,today);
 }
 private RetentionApplicationStatus status(RetentionCalculation c) { return switch(c.status()) {case "RETENTION_EXPIRED" -> RetentionApplicationStatus.DISPOSITION_ELIGIBLE; case "ACTIVE" -> RetentionApplicationStatus.RETENTION_ACTIVE; case "PERMANENT" -> RetentionApplicationStatus.PERMANENT; default -> RetentionApplicationStatus.CONFIGURATION_EXCEPTION;}; }
}
