package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.OfflinePunchSync;
import in.gov.jci.hrms.dto.PunchOutcome;
import in.gov.jci.hrms.dto.PunchSubmission;
import in.gov.jci.hrms.exception.PunchRejectedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Offline punch synchronisation. The device queues immutable events (stable client UUID, employee-independent evidence, captured timestamp, local offset, device
 * sequence) and delivers them AT LEAST ONCE; this service makes the processing idempotent:
 *
 *  - a duplicate retry / a retry after a timeout that DID succeed returns DUPLICATE_IGNORED with the original punch (never a second one);
 *  - events may arrive out of order and after newer online punches - each is attributed by its OWN captured time, and First-In/Last-Out is recomputed from evidence;
 *  - a batch is processed event-by-event, each in its own transaction, so one failure never blocks the rest (partial batch failure);
 *  - a rejected event (revoked/stale device, inactive employee, failed face, impossible clock) is stored as evidence and returned with a stable code - never discarded;
 *  - a punch landing in a period that is already finalised is accepted as evidence, and the daily recompute raises the single canonical correction requirement.
 *
 * The employee is always the authenticated principal. The events are processed in captured-time order so a device sequence is evaluated against earlier events first.
 */
@Service
public class OfflinePunchSyncService {

    private static final Set<String> WIPE_CODES = Set.of("DEVICE_REVOKED", "EMPLOYEE_INACTIVE");

    private final PunchSubmissionService submissionService;
    private final AttendancePolicyService policyService;
    private final AttendanceAuditService auditService;

    public OfflinePunchSyncService(PunchSubmissionService submissionService, AttendancePolicyService policyService, AttendanceAuditService auditService) {
        this.submissionService = submissionService;
        this.policyService = policyService;
        this.auditService = auditService;
    }

    public OfflinePunchSync.BatchResponse sync(Long employeeId, OfflinePunchSync.BatchRequest request) {
        AttendancePolicyService.Policy policy = policyService.current();
        if (request.events().size() > policy.maxBatchSize()) {
            throw new PunchRejectedException("BATCH_TOO_LARGE", "At most " + policy.maxBatchSize() + " events per sync call");
        }
        // process in captured order but report in the order the device sent them
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < request.events().size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparing((Integer i) -> request.events().get(i).punchTime()));

        OfflinePunchSync.EventResult[] results = new OfflinePunchSync.EventResult[request.events().size()];
        int accepted = 0, duplicates = 0, rejected = 0;
        String cacheAction = "NONE";
        for (int idx : order) {
            OfflinePunchSync.Event e = request.events().get(idx);
            OfflinePunchSync.EventResult result;
            UUID key = parse(e.clientUuid());
            if (key == null) {
                result = new OfflinePunchSync.EventResult(e.clientUuid(), "REJECTED", "CLIENT_UUID_INVALID", null, null);
                auditService.record("PUNCH_REJECTED", employeeId, employeeId, null, "OFFLINE_EVENT", null, "CLIENT_UUID_INVALID", "offline sync event without a valid client key");
            } else {
                result = process(employeeId, key, e, policy);
            }
            results[idx] = result;
            switch (result.status()) {
                case "ACCEPTED" -> accepted++;
                case "DUPLICATE_IGNORED" -> duplicates++;
                default -> rejected++;
            }
            if (WIPE_CODES.contains(result.code())) {
                cacheAction = "WIPE";
            } else if (result.code() != null && result.code().startsWith("FACE_") && !"WIPE".equals(cacheAction)) {
                cacheAction = "REFRESH";
            }
        }
        auditService.record("OFFLINE_SYNC_BATCH", employeeId, employeeId, null, "OFFLINE_BATCH", null, "accepted=" + accepted + ",duplicates=" + duplicates + ",rejected=" + rejected,
                request.events().size() + " event(s) at " + Instant.now());
        return new OfflinePunchSync.BatchResponse(List.of(results), accepted, duplicates, rejected, cacheAction);
    }

    private OfflinePunchSync.EventResult process(Long employeeId, UUID key, OfflinePunchSync.Event e, AttendancePolicyService.Policy policy) {
        PunchSubmission submission = new PunchSubmission(key, e.punchTime(), e.punchType(), e.latitude(), e.longitude(), e.accuracyMeters(), e.deviceId(), null,
                e.deviceSequence(), e.utcOffsetMinutes(), e.faceProbe());
        try {
            PunchOutcome outcome = submissionService.submit(employeeId, submission, true, policy);
            return new OfflinePunchSync.EventResult(key.toString(), outcome.status().name(), outcome.code(),
                    outcome.punch() == null ? null : outcome.punch().getId(), outcome.punch() == null ? null : outcome.punch().getAttendanceDate());
        } catch (RuntimeException ex) {
            // An unexpected failure of ONE event must not fail the batch; the device keeps the event queued and retries (same key => idempotent).
            auditService.record("PUNCH_REJECTED", employeeId, employeeId, null, "OFFLINE_EVENT", key.toString(), "PROCESSING_ERROR", ex.getClass().getSimpleName());
            return new OfflinePunchSync.EventResult(key.toString(), "REJECTED", "PROCESSING_ERROR", null, null);
        }
    }

    private static UUID parse(String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
