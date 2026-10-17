package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.TokenStatus;
import in.gov.jci.hrms.repository.PasswordCredentialTokenRepository;
import in.gov.jci.hrms.security.onboarding.InvitationTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** Token security requirements: SecureRandom + SHA-256, hash-only persistence, 24h expiry, single use, resend invalidates the previous unused token. */
@ExtendWith(MockitoExtension.class)
class PasswordCredentialTokenServiceTest {

    @Mock private PasswordCredentialTokenRepository tokenRepository;

    private PasswordCredentialTokenService service;
    private ApplicationUser user;
    private final InvitationTokenService rawTokenGenerator = new InvitationTokenService();

    @BeforeEach
    void setUp() {
        service = new PasswordCredentialTokenService(tokenRepository, rawTokenGenerator);

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);

        lenient().when(tokenRepository.save(any(PasswordCredentialToken.class))).thenAnswer(inv -> {
            PasswordCredentialToken saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 500L);
            return saved;
        });
        lenient().when(tokenRepository.findByUser_IdAndPurposeAndStatus(1L, TokenPurpose.INITIAL_PASSWORD_SETUP, TokenStatus.PENDING))
                .thenReturn(List.of());
    }

    @Test
    void issue_storesOnlyHash_neverRawToken() {
        PasswordCredentialTokenService.IssuedToken issued = service.issue(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, Duration.ofHours(24));

        assertThat(issued.rawToken()).isNotBlank();
        assertThat(issued.entity().getTokenHash()).isNotEqualTo(issued.rawToken());
        assertThat(issued.entity().getTokenHash()).isEqualTo(rawTokenGenerator.hash(issued.rawToken()));
    }

    @Test
    void issue_setsExpiryToRequestedDuration() {
        Instant before = Instant.now();
        PasswordCredentialTokenService.IssuedToken issued = service.issue(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, Duration.ofHours(24));
        Instant after = Instant.now();

        assertThat(issued.entity().getExpiresAt()).isBetween(before.plus(Duration.ofHours(24)), after.plus(Duration.ofHours(24)));
    }

    @Test
    void issue_supersedesPreviousPendingTokenOfSamePurpose() {
        PasswordCredentialToken previous = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, "old-hash", Instant.now().plusSeconds(3600));
        when(tokenRepository.findByUser_IdAndPurposeAndStatus(1L, TokenPurpose.INITIAL_PASSWORD_SETUP, TokenStatus.PENDING))
                .thenReturn(List.of(previous));

        service.issue(user, TokenPurpose.INITIAL_PASSWORD_SETUP, 99L, Duration.ofHours(24));

        assertThat(previous.getStatus()).isEqualTo(TokenStatus.REVOKED);
        assertThat(previous.getRevokedByUserId()).isEqualTo(99L);
    }

    @Test
    void validate_unknownToken_invalid() {
        when(tokenRepository.findByTokenHash(any())).thenReturn(Optional.empty());

        assertThat(service.validate("nonexistent-raw-token").outcome())
                .isEqualTo(PasswordCredentialTokenService.ValidationOutcome.INVALID);
    }

    @Test
    void validate_expiredPendingToken_expired() {
        String raw = "some-raw-token";
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null,
                rawTokenGenerator.hash(raw), Instant.now().minusSeconds(60));
        when(tokenRepository.findByTokenHash(rawTokenGenerator.hash(raw))).thenReturn(Optional.of(token));

        assertThat(service.validate(raw).outcome()).isEqualTo(PasswordCredentialTokenService.ValidationOutcome.EXPIRED);
    }

    @Test
    void validate_usedToken_used() {
        String raw = "some-raw-token";
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null,
                rawTokenGenerator.hash(raw), Instant.now().plusSeconds(3600));
        token.markUsed(Instant.now());
        when(tokenRepository.findByTokenHash(rawTokenGenerator.hash(raw))).thenReturn(Optional.of(token));

        assertThat(service.validate(raw).outcome()).isEqualTo(PasswordCredentialTokenService.ValidationOutcome.USED);
    }

    @Test
    void consume_validToken_marksUsedAndReturnsIt() {
        String raw = "some-raw-token";
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null,
                rawTokenGenerator.hash(raw), Instant.now().plusSeconds(3600));
        when(tokenRepository.findByTokenHash(rawTokenGenerator.hash(raw))).thenReturn(Optional.of(token));

        PasswordCredentialToken consumed = service.consume(raw);

        assertThat(consumed.getStatus()).isEqualTo(TokenStatus.USED);
        assertThat(consumed.getUsedAt()).isNotNull();
    }

    @Test
    void consume_alreadyUsedToken_throwsAndStaysUsed_singleUseEnforced() {
        String raw = "some-raw-token";
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null,
                rawTokenGenerator.hash(raw), Instant.now().plusSeconds(3600));
        token.markUsed(Instant.now().minusSeconds(10));
        when(tokenRepository.findByTokenHash(rawTokenGenerator.hash(raw))).thenReturn(Optional.of(token));

        assertThatThrownBy(() -> service.consume(raw)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void consume_expiredToken_throwsAndFlipsStatusToExpired() {
        String raw = "some-raw-token";
        PasswordCredentialToken token = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null,
                rawTokenGenerator.hash(raw), Instant.now().minusSeconds(10));
        when(tokenRepository.findByTokenHash(rawTokenGenerator.hash(raw))).thenReturn(Optional.of(token));

        assertThatThrownBy(() -> service.consume(raw)).isInstanceOf(IllegalStateException.class);
        assertThat(token.getStatus()).isEqualTo(TokenStatus.EXPIRED);
    }
}
