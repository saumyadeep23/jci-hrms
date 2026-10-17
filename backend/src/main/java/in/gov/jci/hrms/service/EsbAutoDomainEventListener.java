package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.EsbAutoIngestionRequest;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
/** Thin approved-event adapters; the ingestion service owns all persistence, idempotency and safety checks. */
@Component public class EsbAutoDomainEventListener {
 private final EsbAutoIngestionService ingestion; public EsbAutoDomainEventListener(EsbAutoIngestionService ingestion){this.ingestion=ingestion;}
 private void post(Long employee,String type,String id,java.time.LocalDate effective,java.time.LocalDate orderDate,String ref,java.util.Map<String,Object> body,java.util.List<String> docs,String status){ingestion.ingestApprovedEvent(new EsbAutoIngestionRequest(employee,type,id,status,effective,orderDate,ref,body,docs));}
 @EventListener public void promotion(EsbAutoDomainEvents.OnPromotionApprovedEvent e){post(e.employeeId(),"PROMOTION",e.sourceId()+":career",e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");post(e.employeeId(),"POSTING",e.sourceId()+":posting",e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");}
 @EventListener public void payFixation(EsbAutoDomainEvents.OnPayFixationApprovedEvent e){post(e.employeeId(),"PAY_FIXATION",e.sourceId(),e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");}
 @EventListener public void increment(EsbAutoDomainEvents.OnIncrementApprovedEvent e){post(e.employeeId(),"INCREMENT",e.sourceId(),e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");}
 @EventListener public void ltc(EsbAutoDomainEvents.OnLtcSanctionedEvent e){post(e.employeeId(),"LTC_SANCTION",e.sourceId(),e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"SANCTIONED");}
 @EventListener public void penalty(EsbAutoDomainEvents.OnDisciplinaryPenaltyApprovedEvent e){if(e.finalPenalty()&&!e.exonerated())post(e.employeeId(),"DISCIPLINARY_PENALTY",e.sourceId(),e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");}
 @EventListener public void leave(EsbAutoDomainEvents.OnLeaveAccrualOrEolPostedEvent e){post(e.employeeId(),e.eventType(),e.sourceId(),e.effectiveDate(),null,null,e.payload(),e.documentUris(),"APPROVED");}
 @EventListener public void qualification(EsbAutoDomainEvents.OnHigherQualificationApprovedEvent e){post(e.employeeId(),"HIGHER_QUALIFICATION",e.sourceId(),e.effectiveDate(),e.orderDate(),e.orderReference(),e.payload(),e.documentUris(),"APPROVED");}
}
