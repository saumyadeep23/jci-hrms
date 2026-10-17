package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.EsbHrWorkspaceDtos.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.util.*;
@Service public class EsbHrWorkspaceService {
 private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd-MM-yyyy"),STAMP=DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss").withZone(ZoneId.of("Asia/Kolkata"));
 private final EmployeeRepository employees;private final EsbMasterRepository masters;private final EsbEventLedgerRepository ledger;private final EsbLegacyDraftRepository drafts;private final EsbReconciliationQueueRepository queue;
 public EsbHrWorkspaceService(EmployeeRepository e,EsbMasterRepository m,EsbEventLedgerRepository l,EsbLegacyDraftRepository d,EsbReconciliationQueueRepository q){employees=e;masters=m;ledger=l;drafts=d;queue=q;}
 @Transactional(readOnly=true) public EmployeeSummary getEmployeeSummary(String code){var employee=employees.findByEmployeeCode(code).orElseThrow(()->new IllegalArgumentException("Employee not found: "+code));var master=masters.findByEmployeeIdAndActiveTrue(employee.getId()).orElse(null);if(master==null)return new EmployeeSummary(code,null,"NOT_STARTED",null,0,"NOT_RECORDED");var latest=ledger.findTopByEsbMasterIdOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(master.getId());long flags=queue.countByEsbMasterIdAndStatusIn(master.getId(),List.of("PENDING","IN_REVIEW"));return new EmployeeSummary(code,master.getServiceBookNumber(),latest==null?"NOT_REQUIRED":latest.getEvidenceCompletenessStatus(),latest==null?null:DATE.format(latest.getEffectiveDate()),flags,latest==null?null:latest.getEvidentiaryStatus());}
 @Transactional(readOnly=true) public List<ApprovalItem> getApprovalQueue(String reviewerId){return drafts.findByWorkflowStatusAndCreatedByNot(EsbLegacyWorkflowStatus.SUBMITTED,reviewerId).stream().map(d->new ApprovalItem(d.getId(),d.getEsbMaster().getEmployee().getEmployeeCode(),d.getPartNumber(),d.getEventCategory(),DATE.format(d.getEffectiveDate()),d.getCreatedBy())).toList();}
 @Transactional(readOnly=true) public List<ReconciliationItem> getReconciliationQueue(String issue,String status){List<EsbReconciliationQueue> rows=issue!=null&&!issue.isBlank()&&status!=null&&!status.isBlank()?queue.findByIssueTypeAndStatus(issue,status):status!=null&&!status.isBlank()?queue.findByStatus(status):queue.findAll();return rows.stream().map(this::item).toList();}
 @Transactional public void resolveReconciliationItem(Long id,String notes,String actor){if(notes==null||notes.isBlank()||actor==null||actor.isBlank())throw new IllegalArgumentException("resolution notes and resolver are required");var row=queue.findById(id).orElseThrow(()->new IllegalArgumentException("Reconciliation item not found: "+id));row.resolve(actor);queue.save(row);}
 private ReconciliationItem item(EsbReconciliationQueue q){return new ReconciliationItem(q.getId(),q.getEsbMaster().getEmployee().getEmployeeCode(),q.getEvent().getId(),q.getIssueType(),q.getDescription(),q.getStatus(),STAMP.format(q.getCreatedAtIst()),q.getResolvedBy());}
}
