package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.RpPromotionOrderAudit;
import in.gov.jci.hrms.repository.RpPromotionOrderAuditRepository;
import in.gov.jci.hrms.repository.RpPromotionOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Independent failure boundary: preserves one retryable record after an execution transaction rolls back. */
@Service
public class RpPromotionOrderFailureLogger {
 private final RpPromotionOrderRepository orders; private final RpPromotionOrderAuditRepository audit;
 public RpPromotionOrderFailureLogger(RpPromotionOrderRepository orders,RpPromotionOrderAuditRepository audit){this.orders=orders;this.audit=audit;}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void recordRetryable(UUID id,String actor,RuntimeException failure){var order=orders.findByIdForExecution(id).orElseThrow();if(order.getOrderStatus().name().equals("EXECUTED"))return;order.markRecoverableFailure(failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage());if(!audit.existsByOrder_IdAndActionCode(id,"FAILED"))audit.save(new RpPromotionOrderAudit(order,"FAILED",actor,"IMMEDIATE_POST07_ROLLBACK"));}
}
