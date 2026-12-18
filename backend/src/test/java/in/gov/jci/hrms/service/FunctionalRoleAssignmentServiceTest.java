package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.FunctionalRoleAssignmentRequest;
import in.gov.jci.hrms.dto.FunctionalRoleMasterResponse;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeFunctionalRoleAssignment;
import in.gov.jci.hrms.entity.FunctionalRoleMaster;
import in.gov.jci.hrms.entity.RoleCategory;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FunctionalRoleAssignmentServiceTest {
    @Mock private FunctionalRoleMasterRepository roles;
    @Mock private EmployeeFunctionalRoleAssignmentRepository assignments;
    @Mock private EmployeeRepository employees;
    @Mock private DepartmentRepository departments;
    @Mock private RegionalOfficeRepository offices;
    private FunctionalRoleAssignmentService service;
    private final UUID roleId = UUID.randomUUID();
    private final LocalDate date = LocalDate.of(2026, 12, 18);

    @BeforeEach
    void setUp() {
        service = new FunctionalRoleAssignmentService(roles, assignments, employees, departments, offices);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANAGING_DIRECTOR", "DIRECTOR", "DIRECTOR_FINANCE", "HOD", "REGIONAL_MANAGER", "DPC_MANAGER"})
    void rejectsPostAuthoritiesBeforeCreatingAnyAssignment(String code) {
        var role = new FunctionalRoleMaster(code, code, RoleCategory.FUNCTIONAL);
        when(roles.findById(roleId)).thenReturn(Optional.of(role));

        assertThatThrownBy(() -> service.create(request()))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("Post Authority Management");
        verifyNoInteractions(assignments, employees, departments, offices);
        assertThat(FunctionalRoleMasterResponse.from(role).managedThroughPostAuthority()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHIEF_VIGILANCE_OFFICER", "CISO", "CPIO", "FAA", "VIGILANCE_OFFICER", "ZONAL_MGR"})
    void retainsConcurrentRoleAssignments(String code) {
        var role = new FunctionalRoleMaster(code, code, RoleCategory.FUNCTIONAL);
        Employee holder = employee();
        when(roles.findById(roleId)).thenReturn(Optional.of(role));
        when(employees.findById(42L)).thenReturn(Optional.of(holder));
        when(offices.findById(1L)).thenReturn(Optional.of(mock(in.gov.jci.hrms.entity.RegionalOffice.class)));
        when(assignments.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));

        var result = service.create(request());

        assertThat(result.roleCode()).isEqualTo(code);
        assertThat(result.managedThroughPostAuthority()).isFalse();
        assertThat(FunctionalRoleMasterResponse.from(role).managedThroughPostAuthority()).isFalse();
        verify(assignments).saveAndFlush(any());
    }

    @Test
    void rejectsInactiveRole() {
        var role = new FunctionalRoleMaster("CISO", "CISO", RoleCategory.FUNCTIONAL);
        role.setActive(false);
        when(roles.findById(roleId)).thenReturn(Optional.of(role));
        assertThatThrownBy(() -> service.create(request()))
                .isInstanceOf(MasterDataValidationException.class).hasMessageContaining("Inactive");
        verifyNoInteractions(assignments, employees);
    }

    @Test
    void retainsAndLabelsLegacyPostAssignmentsWithoutChangingThem() {
        var role = new FunctionalRoleMaster("HOD", "Head of Department", RoleCategory.FUNCTIONAL);
        var legacy = new EmployeeFunctionalRoleAssignment(role, employee(), "OLD/1", date, date);
        legacy.setActive(true);
        when(assignments.search(null, null, null, null, false)).thenReturn(List.of(legacy));
        when(roles.findAllByOrderByRoleCodeAsc()).thenReturn(List.of(role));

        var history = service.listAssignments(null, null, null, null, false);

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().managedThroughPostAuthority()).isTrue();
        assertThat(history.getFirst().active()).isTrue();
        assertThat(service.listRoles().getFirst().managedThroughPostAuthority()).isTrue();
        verify(assignments, never()).saveAndFlush(any());
        assertThat(legacy.isActive()).isTrue();
    }

    private FunctionalRoleAssignmentRequest request() {
        return new FunctionalRoleAssignmentRequest(roleId, 42L, null, 1L, "South Bengal", "ORDER/1", date, date, null, false);
    }

    private Employee employee() {
        Employee employee = mock(Employee.class);
        Designation designation = mock(Designation.class);
        when(employee.getDesignation()).thenReturn(designation);
        return employee;
    }
}
