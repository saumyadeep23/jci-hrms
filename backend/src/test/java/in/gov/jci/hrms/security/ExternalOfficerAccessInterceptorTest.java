package in.gov.jci.hrms.security;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.service.ExternalOfficerService;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ExternalOfficerAccessInterceptorTest {
    private Employee employee;
    private ExternalOfficerAccessInterceptor interceptor;
    @BeforeEach void setup() {
        var today=ExternalOfficerService.today();
        employee=new Employee("EXT-0001","External","Officer","official@parent.gov.in",today,new Department("VIG","Vigilance"),new Designation("CVO"));
        employee.configureExternalOfficer("Parent","Director","ORDER","order.pdf",today.minusDays(5),null,"E9","official@parent.gov.in","HR");
        var repository=mock(EmployeeRepository.class); when(repository.findById(1L)).thenReturn(Optional.of(employee));
        interceptor=new ExternalOfficerAccessInterceptor(repository);
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("official@parent.gov.in").claim("employee_id",1).build()));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    private boolean allowed(String path) throws Exception { return interceptor.preHandle(new MockHttpServletRequest("GET",path),new MockHttpServletResponse(),new Object()); }
    @Test void activeChargeCanReachAuthorisedWorkspaces() throws Exception { assertThat(allowed("/api/vigilance/ipr")).isTrue(); }
    @Test void relinquishmentBlocksOldSessionsAndOtherEmployeesClaims() throws Exception {
        employee.endExternalCharge(ExternalOfficerService.today(),ExternalOfficerService.today().plusDays(10));
        assertThat(allowed("/api/admin/users")).isFalse();
        assertThat(allowed("/api/v1/travel-claims/portal/employee/OTHER/claims")).isFalse();
        assertThat(allowed("/api/v1/travel-claims/portal/employee/EXT-0001/claims")).isTrue();
    }
    @Test void noGracePeriodMeansNoClaimAccessAfterRelinquishment() throws Exception {
        employee.endExternalCharge(ExternalOfficerService.today(),null);
        assertThat(allowed("/api/v1/travel-claims/portal/employee/EXT-0001/claims")).isFalse();
        assertThat(allowed("/api/auth/logout")).isTrue();
    }
}
