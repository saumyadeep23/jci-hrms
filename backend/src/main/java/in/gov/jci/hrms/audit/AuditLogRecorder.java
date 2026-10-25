package in.gov.jci.hrms.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.AuditLog;
import in.gov.jci.hrms.repository.AuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class AuditLogRecorder {

    private static final Logger log = LoggerFactory.getLogger(AuditLogRecorder.class);

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditLogRecorder(AuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    public void record(String entityName, Long entityId, AuditAction action,
                        Map<String, Object> before, Map<String, Object> after) {
        recordAs(AuditActor.currentUsername(), entityName, entityId, action, before, after);
    }

    /**
     * Like {@link #record}, but with an explicit acting-username rather than the current Spring
     * Security principal. Needed for events that happen before authentication exists at all -
     * a failed login attempt, a password-reset-triggered account unlock - where
     * {@code AuditActor.currentUsername()} would otherwise record null and lose exactly the
     * identity (which account was targeted) a security reviewer most needs. Client IP is still
     * read from the current request regardless, same as {@link #record}.
     */
    public void recordAs(String actingUsername, String entityName, Long entityId, AuditAction action,
                          Map<String, Object> before, Map<String, Object> after) {
        AuditLog auditLog = new AuditLog(
                entityName, entityId, action,
                actingUsername, AuditActor.currentClientIp(),
                toJson(before), toJson(after)
        );
        auditLogRepository.save(auditLog);
    }

    private String toJson(Map<String, Object> data) {
        if (data == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize audit snapshot; storing null instead", ex);
            return null;
        }
    }
}
