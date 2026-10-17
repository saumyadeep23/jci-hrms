package in.gov.jci.hrms.service;

import org.springframework.stereotype.Service;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Short-lived, measured progress for an attendance-period check. The assessment remains authoritative. */
@Service
public class AttendancePeriodCheckJobService {
    public record Status(String id, String state, int completedDays, int totalDays, int completedPercent, int pendingPercent,
                         String stage, AttendancePeriodService.Assessment assessment, String error) { }
    private static final class Job { volatile String state="RUNNING", stage="Preparing attendance check", error; volatile int done, total; volatile AttendancePeriodService.Assessment assessment; }
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final AttendancePeriodService periods;
    public AttendancePeriodCheckJobService(AttendancePeriodService periods) { this.periods = periods; }
    public String start(int year, int month, Long actor) {
        String id = UUID.randomUUID().toString(); Job job = new Job(); jobs.put(id, job);
        java.util.concurrent.CompletableFuture.runAsync(() -> { try {
            job.assessment = periods.prepare(year, month, actor, (done,total) -> { job.done=done; job.total=total; job.stage = done >= total ? "Compiling results" : "Checking employee attendance days"; });
            job.state="COMPLETED"; job.stage="Check complete";
        } catch (Exception e) { job.state="FAILED"; job.error=e.getMessage(); job.stage="Check could not be completed"; } });
        return id;
    }
    public Status status(String id) {
        Job j=jobs.get(id); if(j==null) throw new IllegalArgumentException("Attendance check job not found");
        int pct=j.total==0 ? ("COMPLETED".equals(j.state)?100:0) : (int)Math.floor(j.done*100.0/j.total);
        return new Status(id,j.state,j.done,j.total,pct,100-pct,j.stage,j.assessment,j.error);
    }
}
