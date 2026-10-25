package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** VAPT remediation (RVAPT-H4): the actual token-rejection mechanism a captured/replayed token after logout runs into. */
@ExtendWith(MockitoExtension.class)
class TokenValidAfterValidatorTest {

    @Mock private ApplicationUserRepository userRepository;

    private TokenValidAfterValidator validator;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        validator = new TokenValidAfterValidator(userRepository);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
    }

    private Jwt jwtIssuedAt(Instant issuedAt) {
        return Jwt.withTokenValue("token-value")
                .header("alg", "HS256")
                .subject("saumyadeep@jcimail.in")
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(3600))
                .claims(claims -> claims.putAll(Map.of("sub", "saumyadeep@jcimail.in")))
                .build();
    }

    @Test
    void tokenIssuedAfterLogout_isAccepted() {
        Instant logoutAt = Instant.now().minus(1, ChronoUnit.HOURS);
        user.invalidateTokensIssuedBefore(logoutAt);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        OAuth2TokenValidatorResult result = validator.validate(jwtIssuedAt(logoutAt.plusSeconds(5)));

        assertThat(result.hasErrors()).isFalse();
    }

    /** The exact scenario RVAPT-H4 closes: a token minted before logout must stop being accepted, even though it has not expired. */
    @Test
    void tokenIssuedBeforeLogout_isRejected() {
        Instant logoutAt = Instant.now();
        user.invalidateTokensIssuedBefore(logoutAt);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        OAuth2TokenValidatorResult result = validator.validate(jwtIssuedAt(logoutAt.minusSeconds(5)));

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    void noLogoutEverRecorded_tokenIsAccepted() {
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        OAuth2TokenValidatorResult result = validator.validate(jwtIssuedAt(Instant.now().minusSeconds(5)));

        assertThat(result.hasErrors()).isFalse();
    }

    @Test
    void unresolvableSubject_failsOpenRatherThanErroring() {
        when(userRepository.findByUsername("ghost@jcimail.in")).thenReturn(Optional.empty());
        Jwt jwt = Jwt.withTokenValue("token-value").header("alg", "HS256").subject("ghost@jcimail.in")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600))
                .claims(claims -> claims.putAll(Map.of("sub", "ghost@jcimail.in"))).build();

        OAuth2TokenValidatorResult result = validator.validate(jwt);

        assertThat(result.hasErrors()).isFalse();
    }

    @Test
    void repeatedLookupsWithinTheCacheWindow_hitTheCacheNotTheRepository() {
        Instant logoutAt = Instant.now();
        user.invalidateTokensIssuedBefore(logoutAt);
        when(userRepository.findByUsername("saumyadeep@jcimail.in")).thenReturn(Optional.of(user));

        validator.validate(jwtIssuedAt(logoutAt.plusSeconds(1)));
        validator.validate(jwtIssuedAt(logoutAt.plusSeconds(2)));
        validator.validate(jwtIssuedAt(logoutAt.plusSeconds(3)));

        org.mockito.Mockito.verify(userRepository, org.mockito.Mockito.times(1)).findByUsername("saumyadeep@jcimail.in");
    }
}
