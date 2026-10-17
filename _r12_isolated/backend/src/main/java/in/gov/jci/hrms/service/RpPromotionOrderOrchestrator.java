package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.RpPromotionOrder;
import org.springframework.stereotype.Service;
import java.util.UUID;

/** Non-transactional boundary around the transactional order service. */
@Service
public class RpPromotionOrderOrchestrator {
 private final RpPromotionOrderService orders; private final RpPromotionOrderFailureLogger failures;
 public RpPromotionOrderOrchestrator(RpPromotionOrderService orders,RpPromotionOrderFailureLogger failures){this.orders=orders;this.failures=failures;}
 public RpPromotionOrder execute(UUID orderId,String actor){try{return orders.execute(orderId,actor);}catch(RuntimeException failure){failures.recordRetryable(orderId,actor,failure);throw failure;}}
}
