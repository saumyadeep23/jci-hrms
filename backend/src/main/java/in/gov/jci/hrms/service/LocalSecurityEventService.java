package in.gov.jci.hrms.service;
import java.util.Map;import java.util.UUID;import org.slf4j.Logger;import org.slf4j.LoggerFactory;
/** Transitional safe sink; V137 persistence integration is required before admission is wired to uploads. */
/** Retained only as a non-bean emergency diagnostic helper. V137 persistence is authoritative. */
public class LocalSecurityEventService implements SecurityEventService { private static final Logger log=LoggerFactory.getLogger(LocalSecurityEventService.class); public void record(String category,String severity,Long actorId,Long subjectId,UUID correlationId,String reasonCode,Map<String,Object> context){log.warn("security event category={} severity={} reason={} correlation={}",category,severity,reasonCode,correlationId);} }
