package in.gov.jci.hrms.dto;
import java.util.List;
public final class EsbHrWorkspaceDtos { private EsbHrWorkspaceDtos(){}
 public record EmployeeSummary(String employeeCode,String serviceBookNumber,String completenessStatus,String latestEventDate,long openReconciliationFlags,String evidentiaryLevel){}
 public record ApprovalItem(Long id,String employeeCode,String partNumber,String eventCategory,String effectiveDate,String createdBy){}
 public record ReconciliationItem(Long id,String employeeCode,Long eventId,String issueType,String description,String status,String createdAtIst,String resolvedBy){}
}
