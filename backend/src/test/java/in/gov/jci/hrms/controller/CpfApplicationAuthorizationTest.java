package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CpfApplicationRequest;
import in.gov.jci.hrms.dto.CpfApplicationResponse;
import in.gov.jci.hrms.security.CpfApplicationSecurity;
import in.gov.jci.hrms.security.EmployeeSelfServiceSecurity;
import in.gov.jci.hrms.service.CpfApplicationService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.beans.factory.annotation.Autowired;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(CpfApplicationAuthorizationTest.Config.class)
class CpfApplicationAuthorizationTest {
    @Autowired CpfApplicationController controller;

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean CpfApplicationService service() {
            CpfApplicationService service = mock(CpfApplicationService.class);
            CpfApplicationResponse response = mock(CpfApplicationResponse.class);
            when(response.id()).thenReturn("test-application");
            when(service.apply(any(), any())).thenReturn(response);
            return service;
        }
        @Bean CpfApplicationController controller(CpfApplicationService service) { return new CpfApplicationController(service); }
        @Bean(name = "employeeSelfService") EmployeeSelfServiceSecurity selfService() { return mock(EmployeeSelfServiceSecurity.class); }
        @Bean(name = "cpfApplicationSec") CpfApplicationSecurity self() { return mock(CpfApplicationSecurity.class); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIN_ADMIN_CPF", "FIN_MAKER_CPF", "FIN_ADMIN"})
    void operationalRolesCanCalculateAndSubmitForAnotherMember(String role) {
        var auth = new UsernamePasswordAuthenticationToken("bs2817@jcimail.in", "unused", AuthorityUtils.createAuthorityList("ROLE_" + role));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            assertThatCode(() -> controller.listApplications(0, 25)).doesNotThrowAnyException();
            assertThatCode(() -> controller.eligibility("2811", "MARRIAGE", null, null, null, null, null, null, auth)).doesNotThrowAnyException();
            assertThat(controller.apply(new CpfApplicationRequest("2811", "MARRIAGE", BigDecimal.TEN, null, null, null, null, null), auth).getStatusCode().value()).isEqualTo(201);
        } finally { SecurityContextHolder.clearContext(); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"FINANCE_ADMIN", "CPF_ADMIN", "SUPER_ADMIN", "USER", "FIN_ADMIN_DISB"})
    void unrelatedRolesCannotCalculateOrSubmitForAnotherMember(String role) {
        var auth = new UsernamePasswordAuthenticationToken("other", "unused", AuthorityUtils.createAuthorityList("ROLE_" + role));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            assertThatThrownBy(() -> controller.listApplications(0, 25)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.eligibility("2811", "MARRIAGE", null, null, null, null, null, null, auth)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.apply(new CpfApplicationRequest("2811", "MARRIAGE", BigDecimal.TEN, null, null, null, null, null), auth)).isInstanceOf(AccessDeniedException.class);
        } finally { SecurityContextHolder.clearContext(); }
    }
}
