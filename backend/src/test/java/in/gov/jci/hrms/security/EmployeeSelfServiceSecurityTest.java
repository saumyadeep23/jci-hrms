package in.gov.jci.hrms.security;

import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class EmployeeSelfServiceSecurityTest {
    @Test void mappedEmployeeNeedsNoEmployeeRole() {
        EmployeeRepository employees = mock(EmployeeRepository.class);
        when(employees.existsById(8L)).thenReturn(true);
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("staff").claim("employee_id", 8L).build();
        assertThat(new EmployeeSelfServiceSecurity(employees).isEmployee(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_HR_ADMIN"))))).isTrue();
    }
    @Test void missingOrUnmappedIdentityFailsClosed() {
        EmployeeRepository employees = mock(EmployeeRepository.class);
        var security = new EmployeeSelfServiceSecurity(employees);
        assertThat(security.isEmployee(null)).isFalse();
        assertThat(security.isEmployee(new AnonymousAuthenticationToken("key", "anonymous", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))))).isFalse();
        var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("unmapped").claim("employee_id", 999L).build();
        assertThat(security.isEmployee(new JwtAuthenticationToken(jwt, List.of()))).isFalse();
    }
}
