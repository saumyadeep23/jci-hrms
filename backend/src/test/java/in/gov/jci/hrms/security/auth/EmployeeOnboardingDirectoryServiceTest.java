package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.dto.EmployeeOnboardingSummaryResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PasswordCredentialRepository;
import in.gov.jci.hrms.repository.UserInvitationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmployeeOnboardingDirectoryServiceTest {
    @Mock private EmployeeRepository employeeRepository;
    @Mock private ApplicationUserRepository userRepository;
    @Mock private PasswordCredentialRepository credentialRepository;
    @Mock private UserInvitationRepository invitationRepository;

    @Test
    void keepsEmployeeIdentitySeparateFromExistingApplicationUserIdentity() {
        Employee provisioned = employee(8L, "EMP-008", "Provisioned Employee");
        Employee notOnboarded = employee(42L, "EMP-042", "Not Onboarded");
        ApplicationUser user = new ApplicationUser(provisioned, "provisioned@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 101L);
        when(employeeRepository.findAll()).thenReturn(List.of(notOnboarded, provisioned));
        when(userRepository.findAll()).thenReturn(List.of(user));
        when(credentialRepository.existsByUser_Id(101L)).thenReturn(false);

        List<EmployeeOnboardingSummaryResponse> rows = new EmployeeOnboardingDirectoryService(
                employeeRepository, userRepository, credentialRepository, invitationRepository).list();

        EmployeeOnboardingSummaryResponse onboarded = rows.stream().filter(row -> row.employeeId().equals(8L)).findFirst().orElseThrow();
        EmployeeOnboardingSummaryResponse pending = rows.stream().filter(row -> row.employeeId().equals(42L)).findFirst().orElseThrow();
        assertThat(onboarded.employeeId()).isEqualTo(8L);
        assertThat(onboarded.userId()).isEqualTo(101L).isNotEqualTo(onboarded.employeeId());
        assertThat(onboarded.onboarded()).isTrue();
        assertThat(pending.employeeId()).isEqualTo(42L);
        assertThat(pending.userId()).isNull();
        assertThat(pending.onboardingStatus()).isEqualTo("Not invited");
        assertThat(EmployeeOnboardingSummaryResponse.class.getRecordComponents()).extracting(component -> component.getName())
                .containsExactly("employeeId", "userId", "invitationId", "invitationStatus", "employeeCode", "employeeName", "designation", "officialEmail", "location", "onboardingStatus", "accountStatus", "onboarded", "personalEmail", "officialAccountEligible");
    }

    private Employee employee(Long id, String code, String firstName) {
        Employee employee = new Employee(code, firstName, "User", firstName.toLowerCase().replace(' ', '.') + "@jcimail.in",
                LocalDate.of(2020, 1, 1), new Department("HR", "Human Resources"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", id);
        employee.setOfficialEmail(firstName.toLowerCase().replace(' ', '.') + "@jcimail.in");
        return employee;
    }
}
