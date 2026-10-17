package in.gov.jci.hrms.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables @Scheduled - ElAccrualService's semi-annual EL accrual job (PIMS
 * ALMS Phase 2, Section 2) is the first scheduled job in this codebase;
 * everything before it (AttendanceLeaveDeductionService etc.) ran inline
 * from a controller-triggered call, not on a timer.
 *
 * <p>On unless {@code hrms.scheduling.enabled=false} - the {@code schema-validation} profile turns it off so a
 * validation-only start can never fire a job against the database it is inspecting.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "hrms.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
