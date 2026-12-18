package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportingAuthorityServiceTest {
    private final LocalDate on=LocalDate.of(2026,12,18);
    private final UUID roleId=UUID.randomUUID();
    private ReportingAuthorityService service;
    private FunctionalRoleMasterRepository roles;
    private EmployeeFunctionalRoleAssignmentRepository assignments;
    private PostIncumbencyRepository incumbencies;
    private PostMasterRepository posts;
    @BeforeEach void setup() {
        roles=mock(FunctionalRoleMasterRepository.class); assignments=mock(EmployeeFunctionalRoleAssignmentRepository.class);
        incumbencies=mock(PostIncumbencyRepository.class); posts=mock(PostMasterRepository.class);
        service=spy(new ReportingAuthorityService(mock(JdbcTemplate.class),mock(EmployeeRepository.class),posts,incumbencies,roles,assignments));
    }
    private Employee employee(long id) {
        Employee e=new Employee("E"+id,"Officer","Name","officer@parent.gov.in",on,new Department("VIG","Vigilance"),new Designation("CVO"));
        ReflectionTestUtils.setField(e,"id",id); return e;
    }
    private void mapping(String purpose) {
        doReturn(List.of(new ReportingAuthorityService.Mapping(1L,1L,purpose,"FUNCTIONAL_ROLE",null,roleId,null,null,on.minusDays(1),null,"ORDER/1"))).when(service).list(1L);
    }
    private void holders(Employee... holders) {
        var role=new FunctionalRoleMaster("CHIEF_VIGILANCE_OFFICER","CVO",RoleCategory.FUNCTIONAL);
        when(roles.findById(roleId)).thenReturn(Optional.of(role));
        when(assignments.findActiveByRoleCode("CHIEF_VIGILANCE_OFFICER",on)).thenReturn(Arrays.stream(holders)
            .map(e->new EmployeeFunctionalRoleAssignment(role,e,"ORDER/1",on,on)).toList());
    }
    @Test void voResolvesExternalCvoWithoutAnySanctionedPost() {
        mapping("REPORTING"); Employee cvo=employee(2);
        cvo.configureExternalOfficer("Parent","Director","ORDER","order.pdf",on.minusDays(1),null,"E9","officer@parent.gov.in","HR");
        holders(cvo);
        var resolved=service.resolve(1L,on).orElseThrow();
        assertThat(resolved.employee()).isSameAs(cvo); assertThat(resolved.post()).isNull(); verifyNoInteractions(posts,incumbencies);
    }
    @Test void missingAmbiguousAndSelfReportingFailClosed() {
        mapping("REPORTING"); holders(); assertThatThrownBy(()->service.resolve(1L,on)).hasMessageContaining("No eligible holder");
        holders(employee(2),employee(3)); assertThatThrownBy(()->service.resolve(1L,on)).hasMessageContaining("More than one");
        holders(employee(1)); assertThatThrownBy(()->service.resolve(1L,on)).hasMessageContaining("own reporting");
    }
    @Test void expiredExternalCvoCannotContinueAsReportingOfficer() {
        mapping("REPORTING"); Employee cvo=employee(2);
        cvo.configureExternalOfficer("Parent","Director","ORDER","order.pdf",on.minusDays(5),on.minusDays(1),"E9",null,"HR"); holders(cvo);
        assertThatThrownBy(()->service.resolve(1L,on)).hasMessageContaining("No eligible holder");
    }
    @Test void reportingMappingDoesNotGrantTourSanctionAuthority() {
        mapping("REPORTING"); assertThat(service.resolve(1L,on,"TOUR_SANCTION")).isEmpty();
        verifyNoInteractions(roles,assignments);
    }
    @Test void effectiveDatesAndAbsentMappingAllowExistingHierarchy() {
        mapping("REPORTING"); assertThat(service.resolve(1L,on.minusDays(2))).isEmpty();
        doReturn(List.of()).when(service).list(1L); assertThat(service.resolve(1L,on)).isEmpty();
    }
}
