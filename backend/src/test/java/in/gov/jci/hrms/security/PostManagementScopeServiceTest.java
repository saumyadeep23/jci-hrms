package in.gov.jci.hrms.security;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.onboarding.UserRoleAssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * POST-03: Verifies that UserRoleAssignmentService.assign() enforces the scope constraint
 * for post-management roles: HR_ADMIN_PERS, HR_ADMIN, AUDITOR, DIRECTOR, and CMD must be
 * assigned with HO or ALL_JCI scope only.  SELF, OFFICE, and REGION are rejected.
 *
 * The DB trigger (ura_post_management_scope_guard in V141) is the defence-in-depth backstop;
 * the service layer is the primary enforcement point tested here.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostManagementScopeServiceTest {

    @Mock private UserRoleAssignmentRepository assignmentRepository;
    @Mock private ApplicationUserRepository userRepository;
    @Mock private AuditLogRecorder auditLogRecorder;
    @Mock private OfficeHierarchyResolver officeHierarchy;

    private UserRoleAssignmentService service;

    @BeforeEach
    void setUp() {
        service = new UserRoleAssignmentService(assignmentRepository, userRepository, auditLogRecorder, officeHierarchy);

        ApplicationUser targetUser = mock(ApplicationUser.class);
        when(userRepository.findById(2L)).thenReturn(Optional.of(targetUser));
        // Office-access scope enforcement (V270): the HO-scope "accepted" cases below now also pass
        // through the HO posting-fitness guard - this test is about the POST_MANAGEMENT_ROLES rule,
        // not posting fitness, so the target is stubbed as HO-posted to keep exercising only that rule.
        when(officeHierarchy.isHeadOffice(any())).thenReturn(true);
        // save is only reached for "accepted" tests; "rejected" tests throw before any repo call.
        // Lenient strictness on the class suppresses UnnecessaryStubbingException for those cases.
        when(assignmentRepository.save(any())).thenAnswer(inv -> {
            UserRoleAssignment ura = inv.getArgument(0);
            ReflectionTestUtils.setField(ura, "id", 99L);
            return ura;
        });
    }

    // ---- HR_ADMIN_PERS ----

    @Test
    void hrAdminPers_withSelfScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.HR_ADMIN_PERS, ScopeType.SELF);
    }

    @Test
    void hrAdminPers_withOfficeScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.HR_ADMIN_PERS, ScopeType.OFFICE);
    }

    @Test
    void hrAdminPers_withRegionScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.HR_ADMIN_PERS, ScopeType.REGION);
    }

    @Test
    void hrAdminPers_withHoScope_succeeds() {
        assertScopeAccepted(ApplicationRole.HR_ADMIN_PERS, ScopeType.HO);
    }

    @Test
    void hrAdminPers_withAllJciScope_succeeds() {
        assertScopeAccepted(ApplicationRole.HR_ADMIN_PERS, ScopeType.ALL_JCI);
    }

    // ---- HR_ADMIN ----

    @Test
    void hrAdmin_withOfficeScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.HR_ADMIN, ScopeType.OFFICE);
    }

    @Test
    void hrAdmin_withHoScope_succeeds() {
        assertScopeAccepted(ApplicationRole.HR_ADMIN, ScopeType.HO);
    }

    // ---- AUDITOR ----

    @Test
    void auditor_withSelfScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.AUDITOR, ScopeType.SELF);
    }

    @Test
    void auditor_withRegionScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.AUDITOR, ScopeType.REGION);
    }

    @Test
    void auditor_withAllJciScope_succeeds() {
        assertScopeAccepted(ApplicationRole.AUDITOR, ScopeType.ALL_JCI);
    }

    // ---- DIRECTOR ----

    @Test
    void director_withOfficeScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.DIRECTOR, ScopeType.OFFICE);
    }

    @Test
    void director_withHoScope_succeeds() {
        assertScopeAccepted(ApplicationRole.DIRECTOR, ScopeType.HO);
    }

    // ---- CMD ----

    @Test
    void cmd_withSelfScope_throwsBusinessRule() {
        assertScopeRejected(ApplicationRole.CMD, ScopeType.SELF);
    }

    @Test
    void cmd_withAllJciScope_succeeds() {
        assertScopeAccepted(ApplicationRole.CMD, ScopeType.ALL_JCI);
    }

    // ---- Roles NOT in the post-management set are unaffected ----

    @Test
    void hrAdminEst_withSelfScope_notRejectedByPostManagementRule() {
        // HR_ADMIN_EST is not in the post-management role set; scope guard does not apply.
        // (Other business rules — like not assigning to self — still apply, hence actingUserId = 1L, targetUserId = 2L.)
        assertScopeAccepted(ApplicationRole.HR_ADMIN_EST, ScopeType.SELF);
    }

    @Test
    void hrMakerEst_withOfficeScope_notRejectedByPostManagementRule() {
        assertScopeAccepted(ApplicationRole.HR_MAKER_EST, ScopeType.OFFICE);
    }

    @Test
    void userRole_withSelfScope_notRejected() {
        assertScopeAccepted(ApplicationRole.USER, ScopeType.SELF);
    }

    // ---- helpers ----

    private void assertScopeRejected(String roleCode, ScopeType scopeType) {
        assertThatThrownBy(() -> service.assign(2L, roleCode, scopeType, null, 1L, "test"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("requires HO or ALL_JCI scope");
    }

    private void assertScopeAccepted(String roleCode, ScopeType scopeType) {
        assertThatCode(() -> service.assign(2L, roleCode, scopeType, null, 1L, "test"))
                .doesNotThrowAnyException();
    }
}
