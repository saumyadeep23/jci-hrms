package in.gov.jci.hrms.config;
import java.time.Clock; import java.time.ZoneId; import org.springframework.context.annotation.Bean; import org.springframework.context.annotation.Configuration; import org.springframework.beans.factory.annotation.Qualifier; import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
/** Single production business clock for Release 09; tests may replace this named bean. */
@Configuration public class RpPromotionTimeConfig { @Bean @Qualifier("rpPromotionClock") @ConditionalOnMissingBean(name="rpPromotionClock") Clock rpPromotionClock(){return Clock.system(ZoneId.of("Asia/Kolkata"));} }
