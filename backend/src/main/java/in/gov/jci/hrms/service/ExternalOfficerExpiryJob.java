package in.gov.jci.hrms.service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component
public class ExternalOfficerExpiryJob {
    private final ExternalOfficerService officers;
    public ExternalOfficerExpiryJob(ExternalOfficerService officers) { this.officers=officers; }
    @Scheduled(fixedDelayString="${hrms.external-officer.expiry-check-ms:60000}")
    public void expire() { officers.expireCharges(); }
}
