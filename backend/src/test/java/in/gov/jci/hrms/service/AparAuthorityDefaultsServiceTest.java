package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.AparAuthorityDefaultsService.AparInitiationDefaults;
import in.gov.jci.hrms.service.SupervisorResolutionService.SupervisorResolution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AparAuthorityDefaultsServiceTest {

    @Mock private EmployeeRepository employeeRepository;
    @Mock private SupervisorResolutionService supervisorResolutionService;
    @Mock private PostAuthorityResolver postAuthorityResolver;

    private AparAuthorityDefaultsService service;

    private Department department;
    private Employee employee;

    @BeforeEach
    void setUp() {
        service = new AparAuthorityDefaultsService(employeeRepository, supervisorResolutionService, postAuthorityResolver);
        department = new Department("HR", "HR Division");
        ReflectionTestUtils.setField(department, "id", 5L);
        Designation designation = new Designation("Officer");
        employee = new Employee("E1", "First", "Last", "e1@x.test", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);
        lenient().when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
    }

    private Employee employee(long id, String code) {
        Employee e = new Employee(code, "First", "Last", code + "@x.test", LocalDate.of(2020, 1, 1), department, new Designation("Officer"));
        ReflectionTestUtils.setField(e, "id", id);
        return e;
    }

    private PostAuthorityResolver.Resolution resolvedHod(Employee holder) {
        PostMaster post = new PostMaster("PC-1", "HOD Post", department, new Designation("HOD"), true);
        ReflectionTestUtils.setField(post, "id", 50L);
        return new PostAuthorityResolver.Resolution(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(5L),
                LocalDate.now(), PostAuthorityResolver.ResolutionStatus.RESOLVED, null, post, holder, AssignmentType.SUBSTANTIVE, null, null);
    }

    private PostAuthorityResolver.Resolution vacantHod() {
        return new PostAuthorityResolver.Resolution(PostAuthorityType.HOD, PostAuthorityResolver.ScopeKey.department(5L),
                LocalDate.now(), PostAuthorityResolver.ResolutionStatus.VACANT, null, null, null, null, "NO_AUTHORITY_CONFIGURED", "not configured");
    }

    @Test
    void suggestsReportingOfficer_fromSupervisorResolutionService() {
        Employee supervisor = employee(2L, "E2");
        PostMaster supervisorPost = new PostMaster("PC-2", "Manager Post", department, new Designation("Manager"), true);
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.of(new SupervisorResolution(supervisor, supervisorPost)));
        when(supervisorResolutionService.resolveSupervisor(eq(2L), any())).thenReturn(Optional.empty());
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(vacantHod());

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.reportingOfficer().isSuggested()).isTrue();
        assertThat(defaults.reportingOfficer().employeeId()).isEqualTo(2L);
        assertThat(defaults.reportingOfficer().reasonCode()).isEqualTo("POST_HIERARCHY");
    }

    @Test
    void suggestsReviewingOfficer_asReportingOfficersOwnSupervisor() {
        Employee reporting = employee(2L, "E2");
        Employee reviewing = employee(3L, "E3");
        PostMaster p2 = new PostMaster("PC-2", "P2", department, new Designation("D2"), true);
        PostMaster p3 = new PostMaster("PC-3", "P3", department, new Designation("D3"), true);
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.of(new SupervisorResolution(reporting, p2)));
        when(supervisorResolutionService.resolveSupervisor(eq(2L), any())).thenReturn(Optional.of(new SupervisorResolution(reviewing, p3)));
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(vacantHod());

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.reviewingOfficer().employeeId()).isEqualTo(3L);
    }

    @Test
    void reviewingOfficerNotSuggested_whenReportingOfficerCannotBeResolved() {
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.empty());
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(vacantHod());

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.reportingOfficer().isSuggested()).isFalse();
        assertThat(defaults.reviewingOfficer().isSuggested()).isFalse();
        assertThat(defaults.reviewingOfficer().reasonCode()).isEqualTo("REPORTING_OFFICER_NOT_RESOLVED");
    }

    @Test
    void suggestsAcceptingAuthority_viaPostAuthorityResolver_forHod() {
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.empty());
        Employee hod = employee(9L, "E9");
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(resolvedHod(hod));

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.acceptingAuthority().isSuggested()).isTrue();
        assertThat(defaults.acceptingAuthority().employeeId()).isEqualTo(9L);
        assertThat(defaults.acceptingAuthority().reasonCode()).isEqualTo("POST_AUTHORITY_HOD");
    }

    @Test
    void acceptingAuthorityNotSuggested_whenEmployeeIsTheirOwnHod_neverAutoSelfAccept() {
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.empty());
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(resolvedHod(employee)); // employee resolves as their own department's HOD

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.acceptingAuthority().isSuggested()).isFalse();
        assertThat(defaults.acceptingAuthority().reasonCode()).isEqualTo("SELF_ACCEPTANCE_NOT_SUGGESTED");
    }

    @Test
    void acceptingAuthorityNotSuggested_whenHodVacantOrAmbiguous() {
        when(supervisorResolutionService.resolveSupervisor(eq(1L), any())).thenReturn(Optional.empty());
        when(postAuthorityResolver.resolve(eq(PostAuthorityType.HOD), eq(PostAuthorityResolver.ScopeKey.department(5L)), any()))
                .thenReturn(vacantHod());

        AparInitiationDefaults defaults = service.suggestDefaults(1L, LocalDate.of(2026, 1, 1));

        assertThat(defaults.acceptingAuthority().isSuggested()).isFalse();
        assertThat(defaults.acceptingAuthority().reasonCode()).isEqualTo("NO_AUTHORITY_CONFIGURED");
    }

    @Test
    void unknownEmployee_throwsNotFound() {
        when(employeeRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.suggestDefaults(99L, LocalDate.now())).isInstanceOf(EmployeeNotFoundException.class);
    }
}
