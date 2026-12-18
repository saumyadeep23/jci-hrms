package in.gov.jci.hrms.service;
import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.dto.ExternalOfficerRequest;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.auth.AuthSessionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExternalOfficerServiceTest {
    private EmployeeRepository employees;
    private EmployeeEmploymentCategoryRepository categories;
    private GradeScaleMasterRepository scales;
    private ApplicationUserRepository users;
    private UserRoleAssignmentRepository access;
    private AuthSessionService sessions;
    private PostIncumbencyService posts;
    private FunctionalRoleAssignmentService roles;
    private EmployeeBankAccountRepository banks;
    private ExternalOfficerService service;
    private JdbcTemplate jdbc;
    private DepartmentRepository departments;
    private DesignationRepository designations;
    private RegionalOfficeRepository offices;
    private final LocalDate today=ExternalOfficerService.today();
    private final UUID cvo=UUID.randomUUID();
    @BeforeEach void setup() {
        employees=mock(EmployeeRepository.class); categories=mock(EmployeeEmploymentCategoryRepository.class); scales=mock(GradeScaleMasterRepository.class);
        users=mock(ApplicationUserRepository.class); access=mock(UserRoleAssignmentRepository.class); sessions=mock(AuthSessionService.class);
        posts=mock(PostIncumbencyService.class); roles=mock(FunctionalRoleAssignmentService.class); banks=mock(EmployeeBankAccountRepository.class);
        departments=mock(DepartmentRepository.class); designations=mock(DesignationRepository.class); offices=mock(RegionalOfficeRepository.class); jdbc=mock(JdbcTemplate.class);
        service=new ExternalOfficerService(employees,departments,designations,offices,categories,banks,scales,posts,roles,users,access,sessions,jdbc,mock(AuditLogRecorder.class));
    }
    private ExternalOfficerRequest request(String email,boolean verified,Long post) {
        return new ExternalOfficerRequest(Salutation.MR,"External","Officer",Gender.MALE,MaritalStatus.MARRIED,LocalDate.of(1970,1,1),
          "ABCDE1234F",email,"9999999999","Parent CPSE","Director",1L,2L,3L,"ORDER/1","order.pdf",today.minusDays(1),today,null,verified,"E9",
          post,post==null?cvo:null,"Bank","Branch","123456789","ABCD0000001","bank.pdf",true);
    }
    private void creationFixtures() {
        var scale=mock(GradeScaleMaster.class); when(scale.getScaleCode()).thenReturn("E9"); when(scale.isActive()).thenReturn(true);
        when(scales.findByScaleCode("E9")).thenReturn(Optional.of(scale));
        when(departments.findById(1L)).thenReturn(Optional.of(new Department("VIG","Vigilance")));
        when(designations.findById(2L)).thenReturn(Optional.of(new Designation("Director")));
        when(offices.findById(3L)).thenReturn(Optional.of(mock(RegionalOffice.class)));
        when(jdbc.queryForObject(anyString(),eq(String.class))).thenReturn("EXT-0001");
        when(employees.saveAndFlush(any())).thenAnswer(call->{ Employee e=call.getArgument(0); ReflectionTestUtils.setField(e,"id",10L); return e; });
    }
    @ParameterizedTest @ValueSource(strings={"officer@jcimail.in","officer@parent.gov.in"})
    void createsIdentityAndFunctionalChargeWithoutCompensation(String email) {
        creationFixtures(); var result=service.create(request(email,true,null),"hr@jcimail.in");
        assertThat(result.employeeCode()).isEqualTo("EXT-0001");
        verify(categories).save(argThat(c->c.getEmploymentCategory()==EmploymentCategory.EXTERNAL_OFFICER));
        verify(banks).save(argThat(b->b.getVerifiedAt()!=null && "bank.pdf".equals(b.getCancelledChequeS3Key())));
        verify(roles).create(argThat(r->r.employeeId().equals(10L) && r.roleId().equals(cvo) && r.orderDate().equals(today.minusDays(1))));
        verifyNoInteractions(posts);
    }
    @Test void externalPostUsesAdditionalCharge() {
        creationFixtures(); service.create(request("officer@jcimail.in",false,9L),"HR");
        verify(posts).create(argThat(r->r.postId().equals(9L) && r.assignmentType()==AssignmentType.ADDITIONAL_CHARGE)); verifyNoInteractions(roles);
    }
    @Test void unverifiedAndPersonalEmailCannotObtainOfficialAccess() {
        assertThatThrownBy(()->service.create(request("officer@parent.gov.in",false,null),"HR")).hasMessageContaining("verified");
        assertThatThrownBy(()->service.create(request("officer@gmail.com",true,null),"HR")).hasMessageContaining("personal");
        verifyNoInteractions(employees,categories,roles,posts,banks);
    }
    @Test void relinquishmentRevokesApproverRolesAndSessionsButPreservesBaselineAndIdentity() {
        Employee e=new Employee("EXT-0001","External","Officer","officer@parent.gov.in",today,new Department("VIG","Vigilance"),new Designation("CVO"));
        ReflectionTestUtils.setField(e,"id",10L); e.configureExternalOfficer("Parent","Director","ORDER","order.pdf",today,null,"E9",e.getPersonalEmail(),"HR");
        var user=new ApplicationUser(e,e.getPersonalEmail()); ReflectionTestUtils.setField(user,"id",5L);
        var baseline=new UserRoleAssignment(user,"USER",ScopeType.SELF,null,1L); var privileged=new UserRoleAssignment(user,"CVO",ScopeType.ALL_JCI,null,1L);
        when(employees.findById(10L)).thenReturn(Optional.of(e)); when(users.findByEmployee_Id(10L)).thenReturn(Optional.of(user));
        when(access.findByUser_IdAndRevokedAtIsNull(5L)).thenReturn(List.of(baseline,privileged));
        service.close(10L,new ExternalOfficerService.Closure(today,today.plusDays(10)),"HR");
        assertThat(baseline.isActive()).isTrue(); assertThat(privileged.isActive()).isFalse(); assertThat(user.getTokenValidAfter()).isNotNull();
        assertThat(e.isExternalChargeClosed()).isTrue(); assertThat(e.hasExternalReimbursementAccess(today.plusDays(1))).isTrue();
        verify(sessions).revokeActiveSession(5L,"HR","EXTERNAL_CHARGE_ENDED"); verify(employees,never()).delete(any(Employee.class));
    }
    @Test void subsequentTenureReusesPersonnelIdentityAndDoesNotCreateAnotherLogin() {
        creationFixtures();
        Employee e=new Employee("EXT-0001","External","Officer","officer@parent.gov.in",today.minusDays(30),new Department("VIG","Vigilance"),new Designation("CVO"));
        ReflectionTestUtils.setField(e,"id",10L); e.setOfficialEmail(e.getPersonalEmail());
        e.configureExternalOfficer("Parent","Director","OLD","old.pdf",today.minusDays(30),today.minusDays(1),"E9",e.getPersonalEmail(),"HR");
        e.endExternalCharge(today.minusDays(1),null);
        when(employees.findById(10L)).thenReturn(Optional.of(e));
        var result=service.renew(10L,new ExternalOfficerService.Renewal(today,null,"NEW","new.pdf",today.minusDays(1),"E9",null,cvo),"HR");
        assertThat(result.employeeId()).isEqualTo(10L); assertThat(result.employeeCode()).isEqualTo("EXT-0001");
        verify(roles).create(argThat(r->r.employeeId().equals(10L) && r.officeOrderRef().equals("NEW")));
        verifyNoInteractions(users,sessions); assertThat(e.isExternalChargeClosed()).isFalse();
    }
}
