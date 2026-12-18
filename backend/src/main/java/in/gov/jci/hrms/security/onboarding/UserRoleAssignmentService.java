package in.gov.jci.hrms.security.onboarding;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.ApplicationRole;
import in.gov.jci.hrms.security.OfficeHierarchyResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RBAC_SECURITY_REQUIREMENTS.md §12 (role assignment security) and §11 (last-SYSTEM_ADMIN
 * invariant). Permission to call this at all (RbacPermission.USER_ROLE_ASSIGN) is enforced at the
 * controller layer; this service enforces the business invariants that hold regardless of who is
 * calling.
 */
@Service
@Transactional(readOnly = true)
public class UserRoleAssignmentService {

    // POST-03: These roles govern organisation-wide sanctioned-seat data and must always be
    // assigned at HO or ALL_JCI scope.  SELF, OFFICE, and REGION would grant misleadingly
    // narrow access to an inventory that has no per-office partitioning in this schema.
    private static final Set<String> POST_MANAGEMENT_ROLES = Set.of(
            ApplicationRole.HR_ADMIN_PERS, ApplicationRole.HR_ADMIN,
            ApplicationRole.AUDITOR, ApplicationRole.DIRECTOR, ApplicationRole.CMD);

    private final UserRoleAssignmentRepository assignmentRepository;
    private final ApplicationUserRepository userRepository;
    private final AuditLogRecorder auditLogRecorder;
    private final OfficeHierarchyResolver officeHierarchy;

    public UserRoleAssignmentService(UserRoleAssignmentRepository assignmentRepository, ApplicationUserRepository userRepository,
                                      AuditLogRecorder auditLogRecorder, OfficeHierarchyResolver officeHierarchy) {
        this.assignmentRepository = assignmentRepository;
        this.userRepository = userRepository;
        this.auditLogRecorder = auditLogRecorder;
        this.officeHierarchy = officeHierarchy;
    }

    @Transactional
    public UserRoleAssignment assign(Long targetUserId, String roleCode, ScopeType scopeType, Long scopeValue, Long actingUserId, String reason) {
        requireNotSelf(targetUserId, actingUserId, "assign a role to themselves");
        // Office-access scope enforcement (V270): OFFICE/REGION/HO are resolved live from the
        // assignee's current posting (RbacSecurity), never from a value frozen at assignment time.
        if (scopeValue != null) {
            throw new BusinessRuleViolationException(
                    "scope_value is no longer used for any scope type (" + scopeType + "); OFFICE/REGION/HO "
                    + "are resolved live from the assignee's current posting - pass scopeValue=null");
        }
        if (POST_MANAGEMENT_ROLES.contains(roleCode)
                && scopeType != ScopeType.HO && scopeType != ScopeType.ALL_JCI) {
            throw new BusinessRuleViolationException(
                    "Role " + roleCode + " governs organisation-wide post management data and "
                    + "requires HO or ALL_JCI scope; " + scopeType + " is not permitted");
        }
        ApplicationUser targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new MasterDataNotFoundException("Application User", targetUserId));
        if(targetUser.getEmployee().isExternalOfficer() && ApplicationRole.SYSTEM_ADMIN.equals(roleCode))
            throw new BusinessRuleViolationException("External-officer appointments cannot grant System Administrator access");
        if(targetUser.getEmployee().isExternalOfficer() && !targetUser.getEmployee().hasActiveExternalCharge(in.gov.jci.hrms.service.ExternalOfficerService.today())
                && !ApplicationRole.USER.equals(roleCode)) throw new BusinessRuleViolationException("External charge is not active; approval roles cannot be assigned");
        if (OnboardingEmailPolicy.personalAccount(targetUser.getEmployee(), targetUser.getUsername())
                && (!ApplicationRole.USER.equals(roleCode) || scopeType != ScopeType.SELF)) {
            throw new BusinessRuleViolationException("Personal email accounts may only have USER access with SELF scope");
        }
        if (scopeType == ScopeType.HO || scopeType == ScopeType.REGION) {
            requireFitPostingForOfficeScope(scopeType, roleCode, targetUser);
        }

        // Idempotent (RBAC_SECURITY_REQUIREMENTS.md §15/instruction 75): an identical already-active
        // assignment is returned as-is rather than duplicated. uq_user_role_assignments_active
        // (V94) is the concurrency-safe backstop if two such calls race.
        List<UserRoleAssignment> existing = assignmentRepository.findByUser_IdAndRoleCodeAndRevokedAtIsNull(targetUserId, roleCode);
        for (UserRoleAssignment candidate : existing) {
            if (candidate.getScopeType() == scopeType
                    && (candidate.getScopeValue() == null ? scopeValue == null : candidate.getScopeValue().equals(scopeValue))) {
                return candidate;
            }
        }

        UserRoleAssignment assignment = assignmentRepository.save(
                new UserRoleAssignment(targetUser, roleCode, scopeType, scopeValue, actingUserId));
        auditLogRecorder.record("UserRoleAssignment", assignment.getId(), AuditAction.CREATE, null,
                Map.of("event", "ROLE_ASSIGNED", "targetUserId", targetUserId, "roleCode", roleCode,
                        "scopeType", scopeType.name(), "assignedBy", actingUserId));
        return assignment;
    }

    @Transactional
    public void revoke(Long assignmentId, Long actingUserId, String reason) {
        UserRoleAssignment assignment = assignmentRepository.findById(assignmentId)
                .orElseThrow(() -> new MasterDataNotFoundException("User Role Assignment", assignmentId));
        requireNotSelf(assignment.getUser().getId(), actingUserId, "revoke their own role");
        if (!assignment.isActive()) {
            throw new BusinessRuleViolationException("User role assignment " + assignmentId + " is already revoked");
        }
        if (ApplicationRole.SYSTEM_ADMIN.equals(assignment.getRoleCode())) {
            // Row-locked count (see repository javadoc) - genuinely concurrency-safe, not just a
            // check-then-update race (RBAC_SECURITY_REQUIREMENTS.md §11).
            long activeSystemAdmins = assignmentRepository.countActiveByRoleCodeForUpdate(ApplicationRole.SYSTEM_ADMIN);
            if (activeSystemAdmins <= 1) {
                throw new BusinessRuleViolationException("Cannot revoke the last active SYSTEM_ADMIN assignment");
            }
        }
        assignment.revoke(actingUserId, reason);
        auditLogRecorder.record("UserRoleAssignment", assignmentId, AuditAction.UPDATE, null,
                Map.of("event", "ROLE_REVOKED", "revokedBy", actingUserId));
    }

    /**
     * Fail-fast counterpart to RbacSecurity's always-authoritative live check: HO scope requires
     * the assignee's own current posting to resolve to a HEAD_OFFICE row; REGION scope requires it
     * to resolve to a REGIONAL_OFFICE or SUBORDINATE_OFFICE row (with a resolvable REGIONAL_OFFICE
     * parent) and not HEAD_OFFICE. Posting resolution mirrors OfficeHierarchyResolver exactly (RO
     * directly, or via the employee's DPC) so this never diverges from what RbacSecurity will
     * actually enforce at check time. The V270 trg_ura_office_scope_fitness_guard trigger is the
     * defence-in-depth backstop for a direct SQL insert bypassing this service.
     */
    private void requireFitPostingForOfficeScope(ScopeType scopeType, String roleCode, ApplicationUser targetUser) {
        RegionalOffice posting = officeHierarchy.postingOfficeOf(targetUser.getEmployee());
        if (scopeType == ScopeType.HO && !officeHierarchy.isHeadOffice(posting)) {
            throw new BusinessRuleViolationException(
                    "HO scope requires the assignee's current posting to be a Head Office; " + roleCode
                    + " target is posted at " + (posting == null ? "an unresolved office" : posting.getCode()));
        }
        if (scopeType == ScopeType.REGION
                && (officeHierarchy.isHeadOffice(posting) || !officeHierarchy.isRegionEligible(posting))) {
            throw new BusinessRuleViolationException(
                    "REGION scope requires the assignee's current posting to be a Regional Office or a "
                    + "Subordinate Office with a resolvable parent region, and not Head Office; " + roleCode
                    + " target is posted at " + (posting == null ? "an unresolved office" : posting.getCode()));
        }
    }

    private void requireNotSelf(Long targetUserId, Long actingUserId, String action) {
        if (actingUserId != null && actingUserId.equals(targetUserId)) {
            throw new AccessDeniedException("A user may not " + action + " - self-escalation/self-revocation is not permitted");
        }
    }
}
