package in.gov.jci.hrms.testsupport;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Qualifier;

/** Import explicitly in Release 09 integration tests to control IST business time. */
@TestConfiguration
public class RpPromotionTestClockConfiguration {
 @Bean(name="rpPromotionClock") @Qualifier("rpPromotionClock") MutableIstClock rpPromotionClock(){return new MutableIstClock(Instant.parse("2026-01-01T00:00:01Z"));}
}
