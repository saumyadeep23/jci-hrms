package in.gov.jci.hrms.service;
import java.util.Map;
import java.util.UUID;
public interface SecurityEventService {
 void record(String category, String severity, Long actorId, Long subjectId, UUID correlationId, String reasonCode, Map<String,Object> safeContext);
}
