package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.AdminUserSummaryResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.PasswordCredentialRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Backs GET /api/admin/users (USER_VIEW) - see AdminUserController. */
@Service
@Transactional(readOnly = true)
public class AdminUserQueryService {

    private final ApplicationUserRepository userRepository;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final PasswordCredentialRepository credentialRepository;

    public AdminUserQueryService(ApplicationUserRepository userRepository, UserRoleAssignmentRepository assignmentRepository,
                                  PasswordCredentialRepository credentialRepository) {
        this.userRepository = userRepository;
        this.assignmentRepository = assignmentRepository;
        this.credentialRepository = credentialRepository;
    }

    public List<AdminUserSummaryResponse> listAll() {
        List<ApplicationUser> users = userRepository.findAll();

        Map<Long, List<String>> rolesByUserId = assignmentRepository.findByRevokedAtIsNull().stream()
                .collect(Collectors.groupingBy(a -> a.getUser().getId(),
                        Collectors.mapping(UserRoleAssignment::getRoleCode, Collectors.toList())));
        Set<Long> userIdsWithCredential = credentialRepository.findAll().stream()
                .map(c -> c.getUser().getId())
                .collect(Collectors.toSet());

        return users.stream()
                .map(user -> new AdminUserSummaryResponse(
                        user.getId(),
                        user.getEmployee().getId(),
                        user.getEmployee().getEmployeeCode(),
                        user.getEmployee().getFullName(),
                        user.getUsername(),
                        user.getStatus().name(),
                        userIdsWithCredential.contains(user.getId()),
                        rolesByUserId.getOrDefault(user.getId(), List.of())))
                .toList();
    }
}
