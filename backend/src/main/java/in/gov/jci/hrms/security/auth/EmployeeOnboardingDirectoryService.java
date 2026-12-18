package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.EmployeeOnboardingSummaryResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PasswordCredentialRepository;
import in.gov.jci.hrms.repository.UserInvitationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.List;

/** Read-only directory used by user administration to distinguish every employee from provisioned users. */
@Service
@Transactional(readOnly = true)
public class EmployeeOnboardingDirectoryService {
    private final EmployeeRepository employeeRepository;
    private final ApplicationUserRepository userRepository;
    private final PasswordCredentialRepository credentialRepository;
    private final UserInvitationRepository invitationRepository;

    public EmployeeOnboardingDirectoryService(EmployeeRepository employeeRepository, ApplicationUserRepository userRepository,
                                              PasswordCredentialRepository credentialRepository, UserInvitationRepository invitationRepository) {
        this.employeeRepository = employeeRepository;
        this.userRepository = userRepository;
        this.credentialRepository = credentialRepository;
        this.invitationRepository = invitationRepository;
    }

    public List<EmployeeOnboardingSummaryResponse> list() {
        Map<Long, ApplicationUser> usersByEmployeeId = userRepository.findAll().stream()
                .collect(Collectors.toMap(user -> user.getEmployee().getId(), user -> user));
        return employeeRepository.findAll().stream()
                .map(employee -> response(employee, usersByEmployeeId.get(employee.getId())))
                .sorted(java.util.Comparator.comparing(EmployeeOnboardingSummaryResponse::employeeCode))
                .toList();
    }

    private EmployeeOnboardingSummaryResponse response(Employee employee, ApplicationUser user) {
        String location = employee.getRegionalOffice() == null ? "—" : employee.getRegionalOffice().getName();
        if (user == null) {
            return new EmployeeOnboardingSummaryResponse(employee.getId(), null, null, null, employee.getEmployeeCode(), employee.getFullName(),
                    employee.getDesignation().getTitle(), employee.getOfficialEmail(), location,
                    "Not invited", null, false, employee.getPersonalEmail(), officialEligible(employee));
        }
        boolean hasPassword = credentialRepository.existsByUser_Id(user.getId());
        String status = hasPassword ? "Password set" : switch (user.getStatus()) {
            case INVITED, PENDING_INVITATION -> "Invitation pending";
            default -> "Password setup pending";
        };
        var invitation = invitationRepository.findTopByUser_IdOrderByIssuedAtDesc(user.getId()).orElse(null);
        return new EmployeeOnboardingSummaryResponse(employee.getId(), user.getId(), invitation == null ? null : invitation.getId(), invitation == null ? null : invitation.getStatus().name(), employee.getEmployeeCode(), employee.getFullName(),
                employee.getDesignation().getTitle(), employee.getOfficialEmail(), location,
                status, user.getStatus().name(), true, employee.getPersonalEmail(), officialEligible(employee));
    }
    private boolean officialEligible(Employee e) {
        return in.gov.jci.hrms.security.onboarding.OfficialEmailValidator.validate(e.getOfficialEmail()) == in.gov.jci.hrms.security.onboarding.OfficialEmailValidator.Result.VALID
            || e.isVerifiedExternalOfficialEmail(e.getOfficialEmail());
    }
}
