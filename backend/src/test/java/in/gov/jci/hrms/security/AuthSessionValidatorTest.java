package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuthSession;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Every authenticated request must validate that its session is still ACTIVE - see AuthSessionValidator's own javadoc for the jti-absent fail-open scope decision. */
@ExtendWith(MockitoExtension.class)
class AuthSessionValidatorTest {

    @Mock private AuthSessionRepository sessionRepository;

    private AuthSessionValidator validator;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        validator = new AuthSessionValidator(sessionRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    private Jwt jwtWithId(String jti) {
        return Jwt.withTokenValue("token-value")
                .header("alg", "HS256")
                .claim("sub", "saumyadeep@jcimail.in")
                .jti(jti)
                .issuedAt(Instant.now().minusSeconds(10))
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
    }

    @Test
    void noJtiClaim_passesThrough_devTokensAndOidcAreOutOfScope() {
        Jwt token = Jwt.withTokenValue("token-value").header("alg", "HS256").claim("sub", "dev").build();

        OAuth2TokenValidatorResult result = validator.validate(token);

        assertThat(result.hasErrors()).isFalse();
    }

    @Test
    void activeUnexpiredSession_succeeds_andBumpsLastActivity() {
        AuthSession session = new AuthSession(user, "jti-1", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), "10.0.0.1", "agent");
        when(sessionRepository.findBySessionTokenId("jti-1")).thenReturn(Optional.of(session));

        OAuth2TokenValidatorResult result = validator.validate(jwtWithId("jti-1"));

        assertThat(result.hasErrors()).isFalse();
        verify(sessionRepository).save(session);
    }

    @Test
    void revokedSession_fails() {
        AuthSession session = new AuthSession(user, "jti-2", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), "10.0.0.1", "agent");
        session.revoke(Instant.now(), "LOGOUT");
        when(sessionRepository.findBySessionTokenId("jti-2")).thenReturn(Optional.of(session));

        OAuth2TokenValidatorResult result = validator.validate(jwtWithId("jti-2"));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void expiredSession_fails_evenIfStillMarkedActive() {
        AuthSession session = new AuthSession(user, "jti-3", Instant.now().minusSeconds(7200), Instant.now().minusSeconds(60), "10.0.0.1", "agent");
        when(sessionRepository.findBySessionTokenId("jti-3")).thenReturn(Optional.of(session));

        OAuth2TokenValidatorResult result = validator.validate(jwtWithId("jti-3"));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void unknownSessionTokenId_fails() {
        when(sessionRepository.findBySessionTokenId("jti-missing")).thenReturn(Optional.empty());

        OAuth2TokenValidatorResult result = validator.validate(jwtWithId("jti-missing"));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void secondValidationWithinTheCacheWindow_doesNotHitTheDatabaseAgain() {
        AuthSession session = new AuthSession(user, "jti-4", Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), "10.0.0.1", "agent");
        when(sessionRepository.findBySessionTokenId("jti-4")).thenReturn(Optional.of(session));

        validator.validate(jwtWithId("jti-4"));
        validator.validate(jwtWithId("jti-4"));

        verify(sessionRepository, org.mockito.Mockito.times(1)).findBySessionTokenId("jti-4");
    }
}
