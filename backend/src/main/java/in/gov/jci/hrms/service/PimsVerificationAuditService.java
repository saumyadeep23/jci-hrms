package in.gov.jci.hrms.service;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.AuditAction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Explicit audit events that must survive a rolled-back business transaction (verification refused, stale conflict). Runs in its own
 * transaction. Successful state changes are audited by the entities' own AuditableEntityListener snapshots. Callers pass only safe
 * values (codes, ids, domain names) - never identity numbers, free text or document content.
 */
@Service
public class PimsVerificationAuditService {

    public static final String ENTITY = "PimsDataVerificationEvent";
    public static final String VERIFICATION_REJECTED = "VERIFICATION_REJECTED";
    public static final String STALE_CONFLICT = "STALE_CONFLICT";

    private final AuditLogRecorder recorder;

    public PimsVerificationAuditService(AuditLogRecorder recorder) {
        this.recorder = recorder;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long subjectEmployeeId, String event, Map<String, Object> details) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("event", event);
        if (details != null) {
            after.putAll(details);
        }
        recorder.record(ENTITY, subjectEmployeeId, AuditAction.UPDATE, null, after);
    }
}
