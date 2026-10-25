package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TaxRegimeDeclarationRequest;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.service.EmployeeTaxRegimeDeclarationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Same pattern as RhSelfServiceOwnershipTest: the employee identity used by every call must come from the JWT, never from anything the client supplies. */
@ExtendWith(MockitoExtension.class)
class EssTaxRegimeDeclarationControllerTest {

    @Mock
    private EmployeeTaxRegimeDeclarationService service;

    @Test
    void status_derivesEmployeeIdFromAuthenticatedPrincipal() {
        EssTaxRegimeDeclarationController controller = new EssTaxRegimeDeclarationController(service);
        controller.status(authentication(8L));
        verify(service).status(8L);
    }

    @Test
    void declare_derivesEmployeeIdFromAuthenticatedPrincipal_notFromTheRequestBody() {
        EssTaxRegimeDeclarationController controller = new EssTaxRegimeDeclarationController(service);
        TaxRegimeDeclarationRequest request = new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, "my choice");

        controller.declare(request, authentication(8L));

        verify(service).declare(8L, request);
    }

    @Test
    void declare_withNoEmployeeIdClaim_isRejectedBeforeReachingTheService() {
        EssTaxRegimeDeclarationController controller = new EssTaxRegimeDeclarationController(service);
        TaxRegimeDeclarationRequest request = new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null);
        AnonymousAuthenticationToken noEmployeeClaim = new AnonymousAuthenticationToken(
                "key", "anonymous", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));

        assertThatThrownBy(() -> controller.declare(request, noEmployeeClaim))
                .isInstanceOf(BusinessRuleViolationException.class);
        verify(service, never()).declare(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private JwtAuthenticationToken authentication(Long employeeId) {
        Instant now = Instant.parse("2027-04-05T00:00:00Z");
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").subject("employee")
                .claim("employee_id", employeeId).issuedAt(now).expiresAt(now.plusSeconds(3600)).build();
        return new JwtAuthenticationToken(jwt);
    }
}
