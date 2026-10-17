package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*; import java.time.*;

@Service
@Transactional(readOnly=true)
public class CommutedLeaveLifecycleService {
 private final LeaveApplicationRepository applications; private final EmployeeDocumentRepository documents;
 private final EmployeeRepository employees; private final CommutedLeaveEvidenceEventRepository evidence;
 private final CommutedLeaveClawbackRepository clawbacks; private final LeaveFinancialEventRepository financialEvents;
 private final LeaveLedgerEntryRepository ledger; private final RegularPayFixationRepository fixations; private final DaRateHistoryRepository daRates;
 private final DocumentUploadService uploads;
 public CommutedLeaveLifecycleService(LeaveApplicationRepository applications,EmployeeDocumentRepository documents,EmployeeRepository employees,
   CommutedLeaveEvidenceEventRepository evidence,CommutedLeaveClawbackRepository clawbacks,LeaveFinancialEventRepository financialEvents,
   LeaveLedgerEntryRepository ledger,RegularPayFixationRepository fixations,DaRateHistoryRepository daRates,DocumentUploadService uploads){this.applications=applications;this.documents=documents;this.employees=employees;this.evidence=evidence;this.clawbacks=clawbacks;this.financialEvents=financialEvents;this.ledger=ledger;this.fixations=fixations;this.daRates=daRates;this.uploads=uploads;}

 @Transactional public void recordMedicalSubmission(LeaveApplication a){if(a.getMedicalDocument()!=null)evidence.save(new CommutedLeaveEvidenceEvent(a,"MEDICAL_CERTIFICATE",a.getMedicalDocument(),"SUBMITTED",DocumentVerificationStatus.PENDING,a.getEmployee(),null));}

 @Transactional public LeaveApplication uploadMedicalCertificate(Long applicationId,org.springframework.web.multipart.MultipartFile file,Long employeeId){
  LeaveApplication a=lockMedical(applicationId);requireOwner(a,employeeId);if(a.getStatus()!=LeaveApplicationStatus.DRAFT)throw rule("MEDICAL_CERTIFICATE_REQUIRES_DRAFT_APPLICATION");
  var stored=uploads.upload(file,UploadCategory.OTHER);EmployeeDocument d=new EmployeeDocument(a.getEmployee(),DocumentCategory.OTHER,"Medical certificate (LV-"+a.getId()+")",stored.fileS3Key());d.setMimeType(stored.mimeType());
  a.setMedicalDocument(documents.saveAndFlush(d));a.setMedicalSubmittedAt(Instant.now());a.setMedicalVerificationStatus(DocumentVerificationStatus.PENDING);return a;
 }

 @Transactional public LeaveApplication submitFitness(Long applicationId,Long documentId,LocalDate resumptionDate,Long employeeId){
  LeaveApplication a=lockMedical(applicationId); requireOwner(a,employeeId); if(a.getStatus()!=LeaveApplicationStatus.APPROVED)throw rule("FITNESS_CERTIFICATE_REQUIRES_SANCTIONED_LEAVE");
  if(a.getFitnessDocument()!=null)throw rule("FITNESS_EVIDENCE_ALREADY_SUBMITTED");
  EmployeeDocument d=document(documentId);if(!d.getEmployee().getId().equals(employeeId))throw new org.springframework.security.access.AccessDeniedException("Fitness certificate does not belong to applicant");
  if(resumptionDate==null||!resumptionDate.isAfter(a.getEndDate()))throw rule("INVALID_ACTUAL_RESUMPTION_DATE");
  a.setFitnessDocument(d);a.setFitnessVerificationStatus(DocumentVerificationStatus.PENDING);a.setActualResumptionDate(resumptionDate);
  evidence.save(new CommutedLeaveEvidenceEvent(a,"FITNESS_CERTIFICATE",d,"SUBMITTED",DocumentVerificationStatus.PENDING,a.getEmployee(),null));return a;
 }
 @Transactional public LeaveApplication verifyMedical(Long id,boolean approved,String remarks,Long verifierId){
  LeaveApplication a=lockMedical(id);if(a.getMedicalDocument()==null)throw rule("MEDICAL_CERTIFICATE_REQUIRED");Employee v=employee(verifierId);
  DocumentVerificationStatus s=approved?DocumentVerificationStatus.VERIFIED:DocumentVerificationStatus.REJECTED;a.setMedicalVerificationStatus(s);a.setMedicalVerifiedBy(v);a.setMedicalVerifiedAt(Instant.now());a.setMedicalVerificationRemarks(remarks);
  evidence.save(new CommutedLeaveEvidenceEvent(a,"MEDICAL_CERTIFICATE",a.getMedicalDocument(),approved?"VERIFIED":"REJECTED",s,v,remarks));return a;
 }
 @Transactional public LeaveApplication verifyFitness(Long id,boolean approved,String remarks,Long verifierId){
  LeaveApplication a=lockMedical(id);if(a.getFitnessDocument()==null)throw rule("FITNESS_CERTIFICATE_REQUIRED");Employee v=employee(verifierId);
  DocumentVerificationStatus s=approved?DocumentVerificationStatus.VERIFIED:DocumentVerificationStatus.REJECTED;a.setFitnessVerificationStatus(s);a.setFitnessVerifiedBy(v);a.setFitnessVerifiedAt(Instant.now());
  evidence.save(new CommutedLeaveEvidenceEvent(a,"FITNESS_CERTIFICATE",a.getFitnessDocument(),approved?"VERIFIED":"REJECTED",s,v,remarks));return a;
 }
 @Transactional public CommutedLeaveClawback clawback(Long applicationId,CommutedCessationType cessation,LocalDate date,CommutedClawbackException exception,String exceptionRef,Long actorId,Long approverId){
  var existing=clawbacks.findByApplicationId(applicationId);if(existing.isPresent())return existing.get();
  LeaveApplication a=applications.findForUpdate(applicationId).orElseThrow(()->rule("COMMUTED_LEAVE_NOT_FOUND"));
  if(!"COMMUTED".equals(a.getLeaveType().getCode())||a.getStatus()!=LeaveApplicationStatus.APPROVED)throw rule("SANCTIONED_COMMUTED_LEAVE_REQUIRED");
  if(a.getActualResumptionDate()!=null)throw rule("COMMUTED_CLAWBACK_NOT_APPLICABLE_AFTER_RESUMPTION");
  if(exception!=null&&(exceptionRef==null||exceptionRef.isBlank()))throw rule("CLAWBACK_EXCEPTION_EVIDENCE_REQUIRED");
  Employee actor=employee(actorId),approver=employee(approverId);if(actorId.equals(approverId))throw rule("CLAWBACK_MAKER_CHECKER_REQUIRED");
  BigDecimal amount=exception==null?recoveryAmount(a):BigDecimal.ZERO;
  CommutedLeaveClawback c=clawbacks.saveAndFlush(new CommutedLeaveClawback(a,cessation,date,false,exception,exceptionRef,amount,actor,approver));
  LeaveLedgerEntry correction=new LeaveLedgerEntry(a.getEmployee(),a.getStatutoryDebitEntry().getLeaveType(),date,BigDecimal.ZERO,"Commuted Leave reclassified after "+cessation+"; original history preserved",LeaveLedgerSource.COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION);
  correction.setRelatedLeaveApplication(a);correction.setCorrectionOf(a.getStatutoryDebitEntry());correction.setActorEmployee(actor);correction.setApproverEmployee(approver);correction.setTransactionCategory("COMMUTED_CLAWBACK");correction.setSanctionReference("CLAWBACK-"+c.getId());correction=ledger.saveAndFlush(correction);c.setCorrectionLedgerEntry(correction);
  if(exception==null){LeaveFinancialEvent event=financialEvents.findBySourceTypeAndSourceIdAndEventKindAndStatusNot("COMMUTED_CLAWBACK",c.getId(),"COMMUTED_CLAWBACK_RECOVERY",LeaveFinancialEventStatus.REVERSED).orElseGet(()->financialEvents.saveAndFlush(new LeaveFinancialEvent(a.getEmployee(),"COMMUTED_CLAWBACK",c.getId(),"COMMUTED_CLAWBACK_RECOVERY",amount,date,date.getYear(),date.getMonthValue(),"Excess salary recovery for Commuted Leave application "+applicationId,actor)));c.setFinancialEvent(event);}
  return c;
 }
 private BigDecimal recoveryAmount(LeaveApplication a){
  RegularPayFixation f=fixations.findByEmployee_IdOrderByEffectiveFromAsc(a.getEmployee().getId()).stream().filter(x->!x.getEffectiveFrom().isAfter(a.getStartDate())&&(x.getEffectiveTo()==null||!x.getEffectiveTo().isBefore(a.getStartDate()))).reduce((x,y)->y).orElseThrow(()->rule("PAYROLL_COMPENSATION_NOT_AVAILABLE"));
  ScaleType scale=f.getGradeScale().getScaleType();BigDecimal da=daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(scale,a.getStartDate()).orElseThrow(()->rule("PAYROLL_DA_RATE_NOT_AVAILABLE")).getDaPercentage();
  BigDecimal monthly=f.getBasicPay().multiply(BigDecimal.ONE.add(da.divide(new BigDecimal("100"),10,RoundingMode.HALF_UP)));return monthly.divide(new BigDecimal("60"),10,RoundingMode.HALF_UP).multiply(a.getTotalDays()).setScale(2,RoundingMode.HALF_UP);
 }
 private LeaveApplication lockMedical(Long id){LeaveApplication a=applications.findForUpdate(id).orElseThrow(()->rule("COMMUTED_LEAVE_NOT_FOUND"));if(!"COMMUTED".equals(a.getLeaveType().getCode())||a.getCommutedCategory()!=CommutedLeaveCategory.MEDICAL)throw rule("MEDICAL_COMMUTED_LEAVE_REQUIRED");return a;}
 private void requireOwner(LeaveApplication a,Long id){if(!a.getEmployee().getId().equals(id))throw new org.springframework.security.access.AccessDeniedException("Commuted Leave application does not belong to authenticated employee");}
 private EmployeeDocument document(Long id){return documents.findById(id).orElseThrow(()->rule("DOCUMENT_NOT_FOUND"));} private Employee employee(Long id){return employees.findById(id).orElseThrow(()->rule("EMPLOYEE_NOT_FOUND"));}
 private BusinessRuleViolationException rule(String code){return new BusinessRuleViolationException(code);}
}
