package in.gov.jci.hrms.security;

import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component("stationLeaveSec")
public class StationLeaveSecurity {
    private final StationLeaveRequestRepository repository;
    public StationLeaveSecurity(StationLeaveRequestRepository repository) { this.repository = repository; }
    public boolean isSelf(Authentication authentication, Long id) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        return repository.findById(id).map(r -> r.getEmployee().getId().equals(employeeId)).orElse(false);
    }
    public boolean isReportingAuthority(Authentication authentication, Long id) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        return employeeId != null && repository.findById(id)
                .map(r -> r.getCurrentAssignedTo() != null && employeeId.equals(r.getCurrentAssignedTo().getId()))
                .orElse(false);
    }
}
