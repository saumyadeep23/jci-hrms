package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PasswordCredential;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.PasswordCredentialRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Never stores plaintext - only PasswordEncoder-generated hashes. */
@ExtendWith(MockitoExtension.class)
class PasswordCredentialServiceTest {

    @Mock private PasswordCredentialRepository credentialRepository;

    private PasswordCredentialService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new PasswordCredentialService(credentialRepository, new BCryptPasswordEncoder());

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    @Test
    void setPassword_neverPersistsPlaintext() {
        lenient().when(credentialRepository.findByUser_Id(1L)).thenReturn(Optional.empty());

        service.setPassword(user, "correct horse battery staple");

        org.mockito.ArgumentCaptor<PasswordCredential> captor = org.mockito.ArgumentCaptor.forClass(PasswordCredential.class);
        verify(credentialRepository).save(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).doesNotContain("correct horse battery staple");
        assertThat(captor.getValue().getPasswordHash()).startsWith("$2"); // bcrypt hash prefix
    }

    @Test
    void setPassword_belowPolicyMinimum_throwsAndNeverSaves() {
        assertThatThrownBy(() -> service.setPassword(user, "short"))
                .isInstanceOf(BusinessRuleViolationException.class);
        verify(credentialRepository, never()).save(any());
    }

    @Test
    void verify_correctPassword_true() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        PasswordCredential credential = new PasswordCredential(user, encoder.encode("correct horse battery staple"));
        when(credentialRepository.findByUser_Id(1L)).thenReturn(Optional.of(credential));

        assertThat(service.verify(1L, "correct horse battery staple")).isTrue();
    }

    @Test
    void verify_wrongPassword_false() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        PasswordCredential credential = new PasswordCredential(user, encoder.encode("correct horse battery staple"));
        when(credentialRepository.findByUser_Id(1L)).thenReturn(Optional.of(credential));

        assertThat(service.verify(1L, "wrong password entirely")).isFalse();
    }

    @Test
    void verify_noCredential_falseNotException() {
        when(credentialRepository.findByUser_Id(1L)).thenReturn(Optional.empty());

        assertThat(service.verify(1L, "anything at all here")).isFalse();
    }
}
