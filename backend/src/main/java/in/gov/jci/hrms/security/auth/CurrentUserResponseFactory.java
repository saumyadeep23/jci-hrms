package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.CurrentUserResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Shared by POST /api/auth/login and GET /api/auth/me so both return the identical shape.
 * Deliberately takes an employeeId, not an ApplicationUser - fetching the user AND reading its
 * lazy Employee association must happen in the same transaction/session, and a caller (a
 * @RestController method, or a different @Transactional service method that has already
 * returned) can't hand this class an entity and expect its lazy associations to still be
 * initializable.
 */
@Component
public class CurrentUserResponseFactory {

    private final ApplicationUserRepository userRepository;
    private final UserRoleAssignmentRepository assignmentRepository;

    public CurrentUserResponseFactory(ApplicationUserRepository userRepository, UserRoleAssignmentRepository assignmentRepository) {
        this.userRepository = userRepository;
        this.assignmentRepository = assignmentRepository;
    }

    @Transactional(readOnly = true)
    public CurrentUserResponse buildForEmployee(Long employeeId) {
        ApplicationUser user = userRepository.findByEmployee_Id(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("No application user for employee " + employeeId));

        List<UserRoleAssignment> activeAssignments = assignmentRepository.findByUser_IdAndRevokedAtIsNull(user.getId());
        List<String> roles = activeAssignments.stream().map(UserRoleAssignment::getRoleCode).distinct().toList();
        List<CurrentUserResponse.ScopeSummary> scopes = activeAssignments.stream()
                .map(a -> new CurrentUserResponse.ScopeSummary(a.getRoleCode(), a.getScopeType().name(), a.getScopeValue()))
                .toList();
        List<String> permissions = assignmentRepository.findDistinctPermissionCodesForEmployee(employeeId);

        return new CurrentUserResponse(employeeId, user.getId(), user.getEmployee().getEmployeeCode(), user.getEmployee().getFullName(),
                user.getEmployee().getOfficialEmail(), user.getEmployee().getDesignation().getTitle(), user.getEmployee().getPhotoUrl(),
                roles, scopes, permissions);
    }
}
