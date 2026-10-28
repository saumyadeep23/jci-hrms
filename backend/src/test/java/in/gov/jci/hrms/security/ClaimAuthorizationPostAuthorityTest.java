package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.MedicalClaimAuthorityGateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Effective post authority grants the action, but does not override the user's assigned office scope. */
@ExtendWith(MockitoExtension.class)
class ClaimAuthorizationPostAuthorityTest {
    @Mock RbacSecurity rbac;
    @Mock MedicalClaimRepository medical;
    @Mock EmployeeCeaClaimRepository cea;
    @Mock EmployeeRepository employees;
    @Mock MedicalClaimAuthorityGateService authority;
    @Mock MedicalClaimItemRepository items;
    @Mock ClaimSupplementaryBillRepository bills;
    private ClaimAuthorization guard;
    private JwtAuthenticationToken auth;

    @BeforeEach void setUp() {
        guard = new ClaimAuthorization(rbac, medical, cea, employees, authority, items, bills);
        auth = new JwtAuthenticationToken(Jwt.withTokenValue("synthetic").header("alg", "RS256")
                .subject("test-holder").claim("employee_id", 1L).build());
    }
    private void claim() {
        Employee owner = mock(Employee.class);
        when(owner.getId()).thenReturn(2L);
        MedicalClaim claim = mock(MedicalClaim.class);
        when(claim.getEmployee()).thenReturn(owner);
        when(medical.findById(10L)).thenReturn(Optional.of(claim));
    }
    @Test void directorFinanceIncumbencyAloneCannotReachOtherOffice() {
        claim();
        assertThat(guard.directorFinanceClaim(auth, 10L)).isFalse();
    }
    @Test void directorFinanceIncumbencyAndOfficeCoveragePermitClaimAction() {
        claim(); when(rbac.hasOfficeScope(auth, 2L)).thenReturn(true);
        assertThat(guard.directorFinanceClaim(auth, 10L)).isTrue();
    }
    @Test void managingDirectorIncumbencyAloneCannotReachOtherOffice() {
        claim();
        assertThat(guard.managingDirectorClaim(auth, 10L)).isFalse();
    }
    @Test void managingDirectorIncumbencyAndOfficeCoveragePermitClaimAction() {
        claim(); when(rbac.hasOfficeScope(auth, 2L)).thenReturn(true);
        assertThat(guard.managingDirectorClaim(auth, 10L)).isTrue();
    }
    @Test void postAuthorityDashboardsRequireExplicitAllJciScope() {
        assertThat(guard.directorFinanceAllJci(auth)).isFalse();
        assertThat(guard.managingDirectorAllJci(auth)).isFalse();
        when(rbac.hasAllJciScope(auth)).thenReturn(true);
        assertThat(guard.directorFinanceAllJci(auth)).isTrue();
        assertThat(guard.managingDirectorAllJci(auth)).isTrue();
    }
    @Test void allJciCannotReplaceEffectiveIncumbency() {
        doThrow(new BusinessRuleViolationException("Not the effective post holder")).when(authority).requireCurrentDirectorFinance(1L);
        doThrow(new BusinessRuleViolationException("Not the effective post holder")).when(authority).requireCurrentManagingDirector(1L);
        assertThat(guard.directorFinanceAllJci(auth)).isFalse();
        assertThat(guard.managingDirectorAllJci(auth)).isFalse();
    }
}
