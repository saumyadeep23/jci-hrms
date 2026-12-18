package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.CpfApplicationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CpfApplicationQueueTest {
    @Mock CpfApplicationRepository applications;
    @Mock EmployeeRepository employees;
    @InjectMocks CpfApplicationService service;

    @Test
    void pendingApplicationsAreListedWithoutAnyRecoveryLoan() {
        var application = mock(CpfApplication.class);
        var purpose = mock(CpfWithdrawalPurposeMaster.class);
        var version = mock(CpfWithdrawalRuleVersion.class);
        var type = mock(CpfWithdrawalTypeMaster.class);
        var employee = mock(Employee.class);
        when(application.getId()).thenReturn(UUID.randomUUID());
        when(application.getEmployeeCode()).thenReturn("2811");
        when(application.getStatus()).thenReturn(CpfApplicationStatus.APPLIED);
        when(application.getPurpose()).thenReturn(purpose);
        when(application.getRuleVersion()).thenReturn(version);
        when(version.getId()).thenReturn(UUID.randomUUID());
        when(purpose.getName()).thenReturn("Temporary Hardship");
        when(purpose.getType()).thenReturn(type);
        when(type.isRefundable()).thenReturn(true);
        when(employee.getFullName()).thenReturn("Santu Mondal");
        when(employees.findByEmployeeCode("2811")).thenReturn(Optional.of(employee));
        when(applications.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(application)));
        var result = service.listApplications(0, 25);
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().application().status()).isEqualTo(CpfApplicationStatus.APPLIED);
        assertThat(result.getContent().getFirst().employeeName()).isEqualTo("Santu Mondal");
        assertThat(result.getContent().getFirst().refundable()).isTrue();
    }

    @Test
    void capsPageSizeAndUsesStableNewestFirstOrdering() {
        when(applications.findAll(any(Pageable.class))).thenAnswer(call -> {
            Pageable request = call.getArgument(0);
            assertThat(request.getPageNumber()).isZero();
            assertThat(request.getPageSize()).isEqualTo(100);
            assertThat(request.getSort().getOrderFor("createdAt").isDescending()).isTrue();
            assertThat(request.getSort().getOrderFor("id")).isNotNull();
            return new PageImpl<>(List.of());
        });
        assertThat(service.listApplications(-1, 10000).isEmpty()).isTrue();
    }
}
