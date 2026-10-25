package in.gov.jci.hrms.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Enables @Async - PayrollSalarySlipDispatchService's bulk salary-slip dispatch (Payroll Workspace
 * Reports & Distribution tab) is the first @Async consumer in this codebase; no @Async/@EnableAsync/
 * ExecutorService convention existed anywhere before it (confirmed by search). Bounded on purpose: a
 * bulk dispatch must never flood the SMTP relay or exhaust the shared Hikari pool by running every
 * batch's job fully in parallel - at most {@code maxPoolSize} jobs process concurrently, each one's
 * own recipients still sent one at a time (see PayrollSalarySlipDispatchService.processAsync).
 *
 * <p>Guarded the same way SchedulingConfig guards @EnableScheduling - off during a schema-validation-
 * only start, though nothing here fires without an explicit @Async call either way.
 */
@Configuration
@EnableAsync
@ConditionalOnProperty(name = "hrms.async.enabled", havingValue = "true", matchIfMissing = true)
public class AsyncConfig {

    @Bean(name = "payrollDispatchExecutor")
    public TaskExecutor payrollDispatchExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("payroll-dispatch-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /**
     * TDS Workspace's "Action required: Salary TDS preparation" notification (recipient count is
     * tiny - active FIN_ADMIN/FIN_ADMIN_DISB holders) - a separate, isolated pool from
     * {@code payrollDispatchExecutor} so the two SMTP-sending features never contend for the same
     * bounded queue. A full queue throws TaskRejectedException synchronously on the calling thread;
     * PayrollBatchController catches that around the fire-and-forget dispatch call so it can never
     * fail the calculate() response - the notification row stays queued for the scheduled retry
     * sweep regardless.
     */
    @Bean(name = "tdsNotificationExecutor")
    public TaskExecutor tdsNotificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("tds-notify-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
