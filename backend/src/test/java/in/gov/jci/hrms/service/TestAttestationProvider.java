package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Test-only controllable double, keyed by employee id so concurrently-run tests don't stomp on each other. Defaults to deny - a test must explicitly opt an employee into PASS. */
@Component
@Profile("test")
public class TestAttestationProvider implements AttestationProvider {

    private final Map<Long, Boolean> resultByEmployee = new ConcurrentHashMap<>();

    @Override
    public AttestationResult verify(AttestationRequest request) {
        Boolean pass = resultByEmployee.get(request.employeeId());
        if (pass == null || !pass) {
            return AttestationResult.deny("TEST_ATTESTATION_NOT_CONFIGURED_OR_FORCED_FAIL");
        }
        return new AttestationResult(true, null);
    }

    public void forcePass(Long employeeId) {
        resultByEmployee.put(employeeId, true);
    }

    public void forceFail(Long employeeId) {
        resultByEmployee.put(employeeId, false);
    }
}
