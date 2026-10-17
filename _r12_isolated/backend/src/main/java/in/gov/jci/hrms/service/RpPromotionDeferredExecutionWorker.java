package in.gov.jci.hrms.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs after the IST day boundary; the service still enforces due-date and idempotency. */
@Component
public class RpPromotionDeferredExecutionWorker {
    private final RpPromotionOrderService orders;
    public RpPromotionDeferredExecutionWorker(RpPromotionOrderService orders) { this.orders = orders; }

    @Scheduled(cron = "1 * * * * *", zone = "Asia/Kolkata")
    public void executeDueOrders() {
        for (var id : orders.dueOrderIds()) {
            try { orders.execute(id, "SYSTEM_RP_DEFERRED_EXECUTOR"); }
            catch (RuntimeException failure) { orders.recordDeferredFailure(id, failure); }
        }
    }
}
