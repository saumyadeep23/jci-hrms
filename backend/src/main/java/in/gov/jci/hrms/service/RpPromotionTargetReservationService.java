package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.RpPromotionOrder;
import in.gov.jci.hrms.entity.RpPromotionTargetReservation;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.RpPromotionTargetReservationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owns the only persistent proof that a promotion order owns a reserved post. */
@Service
public class RpPromotionTargetReservationService {
 private final RpPromotionTargetReservationRepository reservations; private final RpAuditContextService auditContext;
 public RpPromotionTargetReservationService(RpPromotionTargetReservationRepository reservations,RpAuditContextService auditContext){this.reservations=reservations;this.auditContext=auditContext;}
 @Transactional public RpPromotionTargetReservation reserve(RpPromotionOrder order,String key,String actor,String correlation){
  var existing=reservations.findByIdempotencyKey(key); if(existing.isPresent()){var r=existing.get();if(r.getOrder().getId().equals(order.getId())&&r.getTargetPost().getId().equals(order.getTargetPost().getId()))return r;throw new IllegalStateException("RESERVATION_IDEMPOTENCY_CONFLICT");}
  var active=reservations.findByTargetPost_IdAndStatus(order.getTargetPost().getId(),"ACTIVE"); if(active.isPresent()){if(active.get().getOrder().getId().equals(order.getId()))return active.get();throw new IllegalStateException("RESERVED_BY_OTHER_ORDER");}
  if(order.getTargetPost().getVacancyStatus()!=VacancyStatus.VACANT)throw new IllegalStateException("UNAVAILABLE_TARGET");
  var role=auditContext.roleFor(actor,"POST_RP_ORDER_EXECUTE"); var r=new RpPromotionTargetReservation(order,order.getTargetPost(),order.getEffectiveDate(),key,actor,role,correlation);
  try { reservations.saveAndFlush(r); order.getTargetPost().setVacancyStatus(VacancyStatus.RESERVED_FOR_PROMOTION); return r; }
  catch(DataIntegrityViolationException ex){throw new IllegalStateException("RESERVED_BY_OTHER_ORDER",ex);}
 }
 @Transactional public void consume(RpPromotionOrder order,String actor){reservations.findByOrder_IdAndStatus(order.getId(),"ACTIVE").ifPresent(r->r.consume(actor,auditContext.roleFor(actor,"POST_RP_ORDER_EXECUTE")));}
 @Transactional public void release(RpPromotionOrder order,String status,String actor){reservations.findByOrder_IdAndStatus(order.getId(),"ACTIVE").ifPresent(r->{r.release(status,actor,auditContext.roleFor(actor,"POST_RP_ORDER_EXECUTE"));if(order.getTargetPost().getVacancyStatus()==VacancyStatus.RESERVED_FOR_PROMOTION)order.getTargetPost().setVacancyStatus(VacancyStatus.VACANT);});}
}
