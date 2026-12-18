package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class AttendancePeriodFinaliseJobServiceTest {
    private static class ControlledPeriod extends AttendancePeriodService {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final boolean fail;
        ControlledPeriod(boolean fail) { super(null, null, null, new DataSourceTransactionManager()); this.fail = fail; }
        @Override
        public Status finalise(int year, int month, Long actor, String name, ProgressListener progress,
                               java.util.function.Consumer<String> stage) {
            calls.incrementAndGet(); progress.update(6200, 6200); stage.accept("Saving the attendance snapshot"); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out"); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
            if (fail) throw new IllegalStateException("Snapshot transaction failed");
            return new Status(PayrollAttendancePeriod.of(year, month), true, 1, 1L, java.time.Instant.now(), false, 0, false, 0, null);
        }
    }

    @Test
    void aFullRecheckIsStillRunningUntilTheSnapshotCommitsAndDuplicateStartsJoinTheSameJob() throws Exception {
        ControlledPeriod periods = new ControlledPeriod(false);
        AttendancePeriodFinaliseJobService jobs = new AttendancePeriodFinaliseJobService(periods);
        try {
            String id = jobs.start(2026, 11, 100L, "HR").id();
            assertThat(periods.entered.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(jobs.status(2026, 11, id).completedDays()).isEqualTo(6200);
            assertThat(jobs.status(2026, 11, id).state()).isEqualTo("RUNNING");
            assertThat(jobs.status(2026, 11, id).result()).isNull();
            assertThat(jobs.start(2026, 11, 101L, "Other HR").id()).isEqualTo(id);
            assertThat(jobs.current(2026, 11).id()).isEqualTo(id);
            assertThatThrownBy(() -> jobs.status(2026, 10, id)).isInstanceOf(in.gov.jci.hrms.exception.MasterDataNotFoundException.class);
            periods.release.countDown();
            await().atMost(Duration.ofSeconds(3)).until(() -> jobs.status(2026, 11, id).state().equals("COMPLETED"));
            assertThat(jobs.status(2026, 11, id).result().finalised()).isTrue();
            assertThat(periods.calls.get()).isEqualTo(1);
        } finally { periods.release.countDown(); jobs.shutdown(); }
    }

    @Test
    void aSnapshotFailureIsReportedAsFailedWithNoSuccessResult() throws Exception {
        ControlledPeriod periods = new ControlledPeriod(true);
        AttendancePeriodFinaliseJobService jobs = new AttendancePeriodFinaliseJobService(periods);
        try {
            String id = jobs.start(2026, 11, 100L, "HR").id();
            assertThat(periods.entered.await(3, TimeUnit.SECONDS)).isTrue();
            periods.release.countDown();
            await().atMost(Duration.ofSeconds(3)).until(() -> jobs.status(2026, 11, id).state().equals("FAILED"));
            assertThat(jobs.status(2026, 11, id).error()).isEqualTo("Snapshot transaction failed");
            assertThat(jobs.status(2026, 11, id).result()).isNull();
        } finally { periods.release.countDown(); jobs.shutdown(); }
    }
}
