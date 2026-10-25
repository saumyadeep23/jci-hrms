package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptRecipient;
import in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus;
import in.gov.jci.hrms.entity.PayrollTdsNotificationStatus;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRecipientRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.security.auth.ApplicationUrlBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the atomic-claim mechanism (point 4 of the second plan review): a recipient already claimed/sent is never processed twice, and a send failure backs off rather than retrying immediately. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PayrollTdsNotificationDispatchServiceTest {

    @Mock private PayrollBatchCalculationAttemptRecipientRepository recipientRepository;
    @Mock private PayrollBatchCalculationAttemptRepository attemptRepository;
    @Mock private EmailService emailService;
    @Mock private ApplicationUrlBuilder urlBuilder;

    private PayrollTdsNotificationDispatchService service;
    private PayrollBatchCalculationAttemptRecipient recipient;
    private PayrollBatchCalculationAttempt attempt;

    @BeforeEach
    void setUp() {
        service = new PayrollTdsNotificationDispatchService(recipientRepository, attemptRepository, emailService, urlBuilder);

        PayrollBatch batch = new PayrollBatch("BATCH-2026-08", 8, 2026, "2026-2027");
        ReflectionTestUtils.setField(batch, "id", 100L);
        Department dept = new Department("FIN", "Finance");
        Designation desg = new Designation("Admin");
        Employee actor = new Employee("EMP-900", "Actor", "One", "actor@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        attempt = new PayrollBatchCalculationAttempt(batch, 1, actor, Instant.now(), null);
        ReflectionTestUtils.setField(attempt, "id", 500L);

        recipient = new PayrollBatchCalculationAttemptRecipient(attempt, null, "finance@example.com");
        ReflectionTestUtils.setField(recipient, "id", 1L);

        when(urlBuilder.tdsReviewUrl(any())).thenReturn("https://hrms.example/tds-workspace?tab=salary-review&batchId=100");
    }

    @Test
    void processOneRecipient_whenAlreadyClaimedByAnother_doesNothing() {
        when(recipientRepository.claim(1L)).thenReturn(0);

        service.processOneRecipient(1L);

        verify(emailService, never()).send(any(), any(), any());
    }

    @Test
    void processOneRecipient_successfulSend_marksSentWithTimestamp() {
        when(recipientRepository.claim(1L)).thenReturn(1);
        when(recipientRepository.findById(1L)).thenReturn(Optional.of(recipient));

        service.processOneRecipient(1L);

        assertThat(recipient.getStatus()).isEqualTo(PayrollTdsNotificationRecipientStatus.SENT);
        assertThat(recipient.getSentAt()).isNotNull();
        verify(emailService).send(org.mockito.ArgumentMatchers.eq("finance@example.com"), anyString(), anyString());
    }

    @Test
    void processOneRecipient_sendFailure_incrementsAttemptCount_andSetsBackoff() {
        when(recipientRepository.claim(1L)).thenReturn(1);
        when(recipientRepository.findById(1L)).thenReturn(Optional.of(recipient));
        doThrow(new RuntimeException("SMTP unavailable")).when(emailService).send(any(), any(), any());

        service.processOneRecipient(1L);

        assertThat(recipient.getStatus()).isEqualTo(PayrollTdsNotificationRecipientStatus.FAILED);
        assertThat(recipient.getAttemptCount()).isEqualTo(1);
        assertThat(recipient.getNextRetryAt()).isNotNull().isAfter(Instant.now());
        assertThat(recipient.getLastError()).contains("SMTP unavailable");
    }

    @Test
    void processOneRecipient_failureAtMaxAttempts_staysPermanentlyFailed_noFurtherRetry() {
        recipient.setAttemptCount(4); // this call will be the 5th (MAX_ATTEMPTS)
        when(recipientRepository.claim(1L)).thenReturn(1);
        when(recipientRepository.findById(1L)).thenReturn(Optional.of(recipient));
        doThrow(new RuntimeException("permanent failure")).when(emailService).send(any(), any(), any());

        service.processOneRecipient(1L);

        assertThat(recipient.getAttemptCount()).isEqualTo(5);
        assertThat(recipient.getNextRetryAt()).isNull(); // no further retry scheduled once capped
    }

    @Test
    void finalizeAttemptNotificationStatus_allSent_marksCompleted() {
        when(attemptRepository.findById(500L)).thenReturn(Optional.of(attempt));
        recipient.setStatus(PayrollTdsNotificationRecipientStatus.SENT);
        when(recipientRepository.findByAttempt_Id(500L)).thenReturn(List.of(recipient));

        service.finalizeAttemptNotificationStatus(500L);

        assertThat(attempt.getNotificationStatus()).isEqualTo(PayrollTdsNotificationStatus.COMPLETED);
    }

    @Test
    void finalizeAttemptNotificationStatus_mixedOutcomes_marksPartiallyCompleted() {
        when(attemptRepository.findById(500L)).thenReturn(Optional.of(attempt));
        recipient.setStatus(PayrollTdsNotificationRecipientStatus.SENT);
        PayrollBatchCalculationAttemptRecipient other = new PayrollBatchCalculationAttemptRecipient(attempt, null, "other@example.com");
        other.setStatus(PayrollTdsNotificationRecipientStatus.FAILED);
        other.setAttemptCount(5);
        when(recipientRepository.findByAttempt_Id(500L)).thenReturn(List.of(recipient, other));

        service.finalizeAttemptNotificationStatus(500L);

        assertThat(attempt.getNotificationStatus()).isEqualTo(PayrollTdsNotificationStatus.PARTIALLY_COMPLETED);
    }

    @Test
    void finalizeAttemptNotificationStatus_noRecipients_marksNotApplicable() {
        when(attemptRepository.findById(500L)).thenReturn(Optional.of(attempt));
        when(recipientRepository.findByAttempt_Id(500L)).thenReturn(List.of());

        service.finalizeAttemptNotificationStatus(500L);

        assertThat(attempt.getNotificationStatus()).isEqualTo(PayrollTdsNotificationStatus.NOT_APPLICABLE);
    }
}
