package in.gov.jci.hrms.service;
import org.springframework.beans.factory.annotation.Value;import org.springframework.stereotype.Service;
@Service public class DefaultTimeSyncHealthProvider implements TimeSyncHealthProvider { private final String source; public DefaultTimeSyncHealthProvider(@Value("${hrms.security-admission.time-source:UNCONFIGURED}")String source){this.source=source;} public TimeSyncHealth health(){return "UNCONFIGURED".equals(source)?TimeSyncHealth.UNKNOWN:TimeSyncHealth.HEALTHY;} public String sourceMetadata(){return source;} }
