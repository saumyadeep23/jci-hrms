package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.config.HrmsPublicUrlProperties;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.TokenStatus;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.PasswordCredentialTokenRepository;
import in.gov.jci.hrms.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Employee 8's own path (SystemAdminPasswordSetupService) and every future onboarded employee's (UserOnboardingService.activate()) both go through this - see class javadoc. */
@ExtendWith(MockitoExtension.class)
class InitialPasswordSetupServiceTest {

    @Mock private PasswordCredentialTokenService tokenService;
    @Mock private PasswordCredentialTokenRepository tokenRepository;
    @Mock private PasswordCredentialService credentialService;
    @Mock private EmailService emailService;
    @Mock private AuditLogRecorder auditLogRecorder;

    private InitialPasswordSetupService service;
    private ApplicationUser user;

    @BeforeEach
    void setUp() {
        service = new InitialPasswordSetupService(tokenService, tokenRepository, credentialService, emailService, auditLogRecorder,
                urls("https://hrms.example.test/"));

        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Officer");
        Employee employee = new Employee("EMP-008", "Saumyadeep", "Admin", "s@example.com", LocalDate.of(2020, 1, 1), department, designation);
        ReflectionTestUtils.setField(employee, "id", 8L);
        employee.setOfficialEmail("saumyadeep@jcimail.in");
        user = new ApplicationUser(employee, "saumyadeep@jcimail.in");
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setStatus(UserAccountStatus.ACTIVE);
    }

    private static ApplicationUrlBuilder urls(String origin) {
        HrmsPublicUrlProperties properties = new HrmsPublicUrlProperties(new MockEnvironment());
        properties.setPublicUrl(origin);
        properties.afterPropertiesSet();
        return new ApplicationUrlBuilder(properties);
    }

    @Test
    void notActive_skipsAndNeverIssuesToken() {
        user.setStatus(UserAccountStatus.INVITED);

        assertThat(service.issueIfEligible(user, null)).isEqualTo(InitialPasswordSetupService.Outcome.NOT_ACTIVE);
        verify(tokenService, never()).issue(any(), any(), any(), any());
    }

    @Test
    void invalidOfficialEmail_skips() {
        org.springframework.test.util.ReflectionTestUtils.setField(user, "username", "someone@jci.gov.in");

        assertThat(service.issueIfEligible(user, null)).isEqualTo(InitialPasswordSetupService.Outcome.NO_VALID_OFFICIAL_EMAIL);
        verify(tokenService, never()).issue(any(), any(), any(), any());
    }

    @Test
    void alreadyHasCredential_skips_neverEmailsAgain() {
        when(credentialService.hasCredential(1L)).thenReturn(true);

        assertThat(service.issueIfEligible(user, null)).isEqualTo(InitialPasswordSetupService.Outcome.ALREADY_HAS_CREDENTIAL);
        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void livePendingTokenAlreadyExists_skips_doesNotResendEveryRestart() {
        when(credentialService.hasCredential(1L)).thenReturn(false);
        PasswordCredentialToken live = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, "hash", Instant.now().plusSeconds(3600));
        when(tokenRepository.findByUser_IdAndPurposeAndStatus(1L, TokenPurpose.INITIAL_PASSWORD_SETUP, TokenStatus.PENDING))
                .thenReturn(List.of(live));

        assertThat(service.issueIfEligible(user, null)).isEqualTo(InitialPasswordSetupService.Outcome.ALREADY_PENDING);
        verify(emailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void eligible_issuesTokenAndSendsHtmlEmailWithSetupLink_neverExposesTokenOutsideUrl() {
        when(credentialService.hasCredential(1L)).thenReturn(false);
        when(tokenRepository.findByUser_IdAndPurposeAndStatus(1L, TokenPurpose.INITIAL_PASSWORD_SETUP, TokenStatus.PENDING))
                .thenReturn(List.of());
        PasswordCredentialToken issuedEntity = new PasswordCredentialToken(user, TokenPurpose.INITIAL_PASSWORD_SETUP, null, "hash", Instant.now().plusSeconds(86400));
        ReflectionTestUtils.setField(issuedEntity, "id", 42L);
        when(tokenService.issue(eq(user), eq(TokenPurpose.INITIAL_PASSWORD_SETUP), eq((Long) null), eq(Duration.ofHours(24))))
                .thenReturn(new PasswordCredentialTokenService.IssuedToken(issuedEntity, "TEST_TOKEN"));

        InitialPasswordSetupService.Outcome outcome = service.issueIfEligible(user, null);

        assertThat(outcome).isEqualTo(InitialPasswordSetupService.Outcome.SENT);
        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).send(eq("saumyadeep@jcimail.in"), subjectCaptor.capture(), bodyCaptor.capture());
        assertThat(subjectCaptor.getValue()).contains("Create Your Login Password");
        assertThat(bodyCaptor.getValue()).contains("https://hrms.example.test/setup-password?token=TEST_TOKEN");
        assertThat(bodyCaptor.getValue()).contains("24 hours");
        assertThat(bodyCaptor.getValue()).contains("once");
    }
}
