package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.CurrentEmployeeResolver;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.testsupport.PersonalFileFixture;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

/** Dedicated P3 acknowledgement binding and replay tests. All identities are synthetic. */
@ExtendWith(MockitoExtension.class)
class PersonalFilePrivacyNoticeServiceSecurityTest {
    private static final long ACTOR = 901L, SUBJECT = 902L, OTHER = 903L;
    private static final Instant NOW = Instant.parse("2030-01-02T03:04:05Z");
    @Mock PrivacyNoticeRepository notices; @Mock PrivacyNoticeAcknowledgementRepository acknowledgements;
    @Mock EmployeeRepository employees; @Mock CurrentEmployeeResolver current; @Mock RbacSecurity rbac; @Mock Authentication authentication;
    PersonalFilePrivacyNoticeService service;
    Employee actor, subject;

    @Test void springCreatesTheServiceUsingItsProductionDependencies() {
        new ApplicationContextRunner()
            .withBean(PrivacyNoticeRepository.class, () -> mock(PrivacyNoticeRepository.class))
            .withBean(PrivacyNoticeAcknowledgementRepository.class, () -> mock(PrivacyNoticeAcknowledgementRepository.class))
            .withBean(EmployeeRepository.class, () -> mock(EmployeeRepository.class))
            .withBean(CurrentEmployeeResolver.class, () -> mock(CurrentEmployeeResolver.class))
            .withBean(RbacSecurity.class, () -> mock(RbacSecurity.class))
            .withBean(PersonalFilePrivacyNoticeService.class)
            .run(context -> assertThat(context).hasSingleBean(PersonalFilePrivacyNoticeService.class));
    }

    @BeforeEach void setUp() {
        service = new PersonalFilePrivacyNoticeService(notices, acknowledgements, employees, current, rbac, Clock.fixed(NOW, ZoneOffset.UTC));
        actor = PersonalFileFixture.employee(ACTOR, "P3-ACTOR"); subject = PersonalFileFixture.employee(SUBJECT, "P3-SUBJECT");
    }
    private void authorisedActor() { when(current.currentEmployeeId(authentication)).thenReturn(ACTOR); when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT)).thenReturn(true); }

    private PrivacyNotice notice(boolean active, Instant from, Instant until, String version) {
        PrivacyNotice n = mock(PrivacyNotice.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(n, "code", "EPF_PRIVACY"); ReflectionTestUtils.setField(n, "version", version);
        ReflectionTestUtils.setField(n, "noticeText", "Synthetic P3 notice"); ReflectionTestUtils.setField(n, "contactText", "security@example.invalid");
        ReflectionTestUtils.setField(n, "active", active); ReflectionTestUtils.setField(n, "effectiveFrom", from); ReflectionTestUtils.setField(n, "effectiveTo", until);
        return n;
    }
    private PrivacyNotice activeNotice() { return notice(true, NOW.minusSeconds(1), null, "TEST-1"); }
    private PrivacyNoticeAcknowledgement acknowledgement(long ackActor, long ackSubject, SecurityAdmissionSource source, PrivacyNotice notice) {
        Employee a = ackActor == ACTOR ? actor : PersonalFileFixture.employee(ackActor, "P3-OTHER-ACTOR");
        Employee s = ackSubject == SUBJECT ? subject : PersonalFileFixture.employee(ackSubject, "P3-OTHER-SUBJECT");
        return new PrivacyNoticeAcknowledgement(notice, a, s, UUID.randomUUID(), source.name(), NOW.minusSeconds(1));
    }

    @Test void activeNotice_returnsOnlyServerPublishedNotice() {
        PrivacyNotice notice=activeNotice(); when(notices.findActive(NOW)).thenReturn(Optional.of(notice));
        assertThat(service.active().version()).isEqualTo("TEST-1");
    }
    @Test void noActiveNotice_failsClosed() {
        when(notices.findActive(NOW)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.active()).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_PRIVACY_NOTICE_UNAVAILABLE");
    }
    @Test void acknowledgement_isServerIssuedAndBoundToActorSubjectAndOperation() {
        authorisedActor();
        PrivacyNotice n = activeNotice(); when(notices.findActive(NOW)).thenReturn(Optional.of(n));
        when(employees.findById(ACTOR)).thenReturn(Optional.of(actor)); when(employees.findById(SUBJECT)).thenReturn(Optional.of(subject));
        ArgumentCaptor<PrivacyNoticeAcknowledgement> saved = ArgumentCaptor.forClass(PrivacyNoticeAcknowledgement.class);
        assertThat(service.acknowledge(authentication, SUBJECT, SecurityAdmissionSource.INITIAL).noticeVersion()).isEqualTo("TEST-1");
        verify(acknowledgements).save(saved.capture());
        assertThat(saved.getValue().getCorrelationId()).isNotNull();
        assertThat(saved.getValue().getNotice()).isSameAs(n);
    }
    @Test void missingAcknowledgement_failsBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.requireAndConsume(authentication, SUBJECT, null, SecurityAdmissionSource.INITIAL))
            .isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_REQUIRED");
        verifyNoInteractions(acknowledgements);
    }
    @Test void randomAcknowledgement_failsClosed() {
        authorisedActor();
        UUID id=UUID.randomUUID(); when(acknowledgements.findByCorrelationId(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.requireAndConsume(authentication, SUBJECT, id, SecurityAdmissionSource.INITIAL))
            .isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_INVALID");
    }
    @Test void validAcknowledgement_isConsumedOnce() {
        authorisedActor();
        PrivacyNoticeAcknowledgement ack=acknowledgement(ACTOR,SUBJECT,SecurityAdmissionSource.INITIAL,activeNotice());
        when(acknowledgements.findByCorrelationId(ack.getCorrelationId())).thenReturn(Optional.of(ack));
        service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL);
        assertThatThrownBy(() -> service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL))
            .isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_PRIVACY_ACKNOWLEDGEMENT_INVALID_OR_REPLAYED");
    }
    @Test void acknowledgementWithWrongActorFailsClosed() {
        authorisedActor();
        PrivacyNoticeAcknowledgement ack=acknowledgement(OTHER,SUBJECT,SecurityAdmissionSource.INITIAL,activeNotice());
        when(acknowledgements.findByCorrelationId(ack.getCorrelationId())).thenReturn(Optional.of(ack));
        assertThatThrownBy(() -> service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL)).isInstanceOf(BusinessRuleViolationException.class);
    }
    @Test void acknowledgementWithWrongEmployeeFailsClosed() {
        authorisedActor();
        PrivacyNoticeAcknowledgement ack=acknowledgement(ACTOR,OTHER,SecurityAdmissionSource.INITIAL,activeNotice());
        when(acknowledgements.findByCorrelationId(ack.getCorrelationId())).thenReturn(Optional.of(ack));
        assertThatThrownBy(() -> service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL)).isInstanceOf(BusinessRuleViolationException.class);
    }
    @Test void acknowledgementWithWrongOperationFailsClosed() {
        authorisedActor();
        PrivacyNoticeAcknowledgement ack=acknowledgement(ACTOR,SUBJECT,SecurityAdmissionSource.REPLACEMENT,activeNotice());
        when(acknowledgements.findByCorrelationId(ack.getCorrelationId())).thenReturn(Optional.of(ack));
        assertThatThrownBy(() -> service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL)).isInstanceOf(BusinessRuleViolationException.class);
    }
    @Test void staleOrSupersededNoticeAcknowledgementFailsClosed() {
        authorisedActor();
        PrivacyNotice stale=notice(false,NOW.minusSeconds(20),NOW.minusSeconds(1),"OLD");
        PrivacyNoticeAcknowledgement ack=acknowledgement(ACTOR,SUBJECT,SecurityAdmissionSource.INITIAL,stale);
        when(acknowledgements.findByCorrelationId(ack.getCorrelationId())).thenReturn(Optional.of(ack));
        assertThatThrownBy(() -> service.requireAndConsume(authentication,SUBJECT,ack.getCorrelationId(),SecurityAdmissionSource.INITIAL)).isInstanceOf(BusinessRuleViolationException.class);
    }
}
