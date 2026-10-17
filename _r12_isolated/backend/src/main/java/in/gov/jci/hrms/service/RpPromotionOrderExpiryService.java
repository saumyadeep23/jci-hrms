package in.gov.jci.hrms.service;
import org.springframework.scheduling.annotation.Scheduled; import org.springframework.stereotype.Component;
/** Releases only expired, unexecuted promotion reservations; never creates postings. */
@Component public class RpPromotionOrderExpiryService { private final RpPromotionOrderService orders; public RpPromotionOrderExpiryService(RpPromotionOrderService orders){this.orders=orders;} @Scheduled(cron="15 5 * * * *",zone="Asia/Kolkata") public void expire(){orders.expireOrders();} }
