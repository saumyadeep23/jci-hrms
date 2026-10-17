package in.gov.jci.hrms.service;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
/** Source modules publish these only after their own approval/finalisation transaction succeeds. */
public final class EsbAutoDomainEvents {
 private EsbAutoDomainEvents(){}
 public record OnPromotionApprovedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> payload,List<String> documentUris){}
 public record OnPayFixationApprovedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> payload,List<String> documentUris){}
 public record OnIncrementApprovedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> payload,List<String> documentUris){}
 public record OnLtcSanctionedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> payload,List<String> documentUris){}
 public record OnDisciplinaryPenaltyApprovedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,boolean finalPenalty,boolean exonerated,Map<String,Object> payload,List<String> documentUris){}
 public record OnLeaveAccrualOrEolPostedEvent(Long employeeId,String sourceId,String eventType,LocalDate effectiveDate,Map<String,Object> payload,List<String> documentUris){}
 public record OnHigherQualificationApprovedEvent(Long employeeId,String sourceId,LocalDate effectiveDate,LocalDate orderDate,String orderReference,Map<String,Object> payload,List<String> documentUris){}
}
