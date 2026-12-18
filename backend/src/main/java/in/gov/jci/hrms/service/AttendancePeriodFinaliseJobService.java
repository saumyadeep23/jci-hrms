package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Measured progress only; AttendancePeriodService still owns all checks, locks and the snapshot transaction. */
@Service
public class AttendancePeriodFinaliseJobService {
    public record Status(String id, String state, String stage, int completedDays, int totalDays,
                         Instant startedAt, Instant lastProgressAt, AttendancePeriodService.Status result, String error) { }
    private static final class Job {
        final String id = UUID.randomUUID().toString();
        final int year, month;
        final Instant startedAt = Instant.now();
        String state = "RUNNING", stage = "Queued for finalisation", error;
        Instant lastProgressAt = startedAt;
        int done, total;
        AttendancePeriodService.Status result;
        Job(int year, int month) { this.year = year; this.month = month; }
        synchronized void stage(String value) { stage = value; lastProgressAt = Instant.now(); }
        synchronized void progress(int done, int total) { this.done = done; this.total = total; lastProgressAt = Instant.now(); }
        synchronized Status status() { return new Status(id, state, stage, done, total, startedAt, lastProgressAt, result, error); }
        synchronized void complete(AttendancePeriodService.Status result) {
            this.result = result; stage = "Finalised successfully"; lastProgressAt = Instant.now(); state = "COMPLETED";
        }
        synchronized void fail(Exception exception) {
            error = exception.getMessage(); stage = "Finalisation could not be completed"; lastProgressAt = Instant.now(); state = "FAILED";
        }
    }
    private final AttendancePeriodService periods;
    private final Map<String, Job> jobs = new HashMap<>();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> { Thread thread = new Thread(task, "attendance-finalisation"); thread.setDaemon(true); return thread; });

    public AttendancePeriodFinaliseJobService(AttendancePeriodService periods) { this.periods = periods; }

    public synchronized Status start(int year, int month, Long actor, String actorName) {
        PayrollAttendancePeriod.of(year, month); // Validate the cycle before accepting background work.
        Status current = current(year, month);
        if (current != null) return current; // Joining an existing operation never starts a second finalisation.
        jobs.values().removeIf(job -> !"RUNNING".equals(job.status().state())
                && job.status().lastProgressAt().isBefore(Instant.now().minusSeconds(86400)));
        Job job = new Job(year, month);
        jobs.put(job.id, job);
        try {
            executor.execute(() -> {
                try { job.complete(periods.finalise(year, month, actor, actorName, job::progress, job::stage)); }
                catch (Exception exception) { job.fail(exception); }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            jobs.remove(job.id);
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Finalisation queue is busy. Please try again shortly.");
        }
        return job.status();
    }

    public synchronized Status current(int year, int month) {
        return jobs.values().stream().filter(job -> job.year == year && job.month == month)
                .map(Job::status).filter(status -> "RUNNING".equals(status.state())).findFirst().orElse(null);
    }

    public synchronized Status status(int year, int month, String id) {
        Job job = jobs.get(id);
        if (job == null || job.year != year || job.month != month)
            throw new MasterDataNotFoundException("Attendance finalisation job", id);
        return job.status();
    }

    @PreDestroy
    public void shutdown() { executor.shutdown(); }
}
