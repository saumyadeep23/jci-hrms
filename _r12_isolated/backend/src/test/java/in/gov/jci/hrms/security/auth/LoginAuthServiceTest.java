package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.exception.InvalidCredentialsException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.LocalJwtMinter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** POST /api/auth/login: every rejection reason must produce the identical InvalidCredentialsException. */
@ExtendWith(MockitoExtension.class)
class LoginAuthServiceTest {

    @Mock private ApplicationUserRepository userRepository;
    @Mock private UserRoleAssignmentRepository assignmentRepository;
    @Mock private PasswordCredentialService credentialService;
    @Mock private LocalJwtMinter jwtMinter;

    private LoginAuthService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new LoginAuthService(userRepository, assignmentRepository, credentialService, jwtMinter, 12);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setStatus(UserAccountStatus.ACTIVE);
    }

    @Test
    void login_unknownEmail_throwsInvalidCredentials() {
        when(userRepository.findByUsername("nobody@jcimail.in")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("nobody@jcimail.in", "whatever-password-here"))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");
    }

    @Test
    void login_wrongPassword_throwsIdenticalExceptionAsUnknownEmail() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "wrong-password")).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "wrong-password"))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");
    }

    @Test
    void login_inactiveAccount_throwsInvalidCredentials_withoutCheckingPassword() {
        user.setStatus(UserAccountStatus.DISABLED);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "any-password-value"))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(credentialService, never()).verify(anyLong(), anyString());
    }

    @Test
    void login_correctPassword_mintsJwtWithEmployeeIdAndRoles() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        UserRoleAssignment assignment = new UserRoleAssignment(user, "SYSTEM_ADMIN", ScopeType.ALL_JCI, null, null);
        when(assignmentRepository.findByUser_IdAndRevokedAtIsNull(1L)).thenReturn(List.of(assignment));
        when(jwtMinter.isAvailable()).thenReturn(true);
        when(jwtMinter.mint(eq("saumyadeep@jcimail.in"), eq(8L), any(), any(Duration.class))).thenReturn("signed.jwt.token");

        LoginAuthService.LoginResult result = service.login("saumyadeep@jcimail.in", "correct horse battery staple");

        assertThat(result.jwt()).isEqualTo("signed.jwt.token");
        assertThat(result.user()).isSameAs(user);
        assertThat(result.employeeId()).isEqualTo(8L);
    }

    @Test
    void login_jwtMinterUnavailable_throwsInvalidCredentials_notAnInternalError() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        when(jwtMinter.isAvailable()).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "correct horse battery staple"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_emailIsTrimmedAndLowercasedBeforeLookup() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(1L, "correct horse battery staple")).thenReturn(true);
        when(assignmentRepository.findByUser_IdAndRevokedAtIsNull(1L)).thenReturn(List.of());
        lenient().when(jwtMinter.isAvailable()).thenReturn(true);
        lenient().when(jwtMinter.mint(anyString(), anyLong(), any(), any(Duration.class))).thenReturn("jwt");

        service.login("  SaumyaDeep@JCIMail.IN  ", "correct horse battery staple");

        verify(userRepository).findByUsername("saumyadeep@jcimail.in");
    }

    @Test
    void login_passwordIsNeverTrimmedOrNormalized() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));
        when(credentialService.verify(eq(1L), anyString())).thenReturn(false);

        assertThatThrownBy(() -> service.login("saumyadeep@jcimail.in", "  padded password  "))
                .isInstanceOf(InvalidCredentialsException.class);

        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        verify(credentialService).verify(eq(1L), passwordCaptor.capture());
        assertThat(passwordCaptor.getValue()).isEqualTo("  padded password  ");
    }
}
