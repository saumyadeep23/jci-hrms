package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptStatus;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.exception.CalculationInProgressException;
import in.gov.jci.hrms.exception.RerunConfirmationRequiredException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRecipientRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PayrollBatchCalculationAttemptServiceTest {

    @Mock private PayrollBatchRepository payrollBatchRepository;
    @Mock private PayrollBatchCalculationAttemptRepository attemptRepository;
    @Mock private PayrollBatchCalculationAttemptRecipientRepository recipientRepository;
    @Mock private ApplicationUserRepository applicationUserRepository;
    @Mock private EmployeeRepository employeeRepository;

    private PayrollBatchCalculationAttemptService service;
    private PayrollBatch batch;
    private Employee actor;

    @BeforeEach
    void setUp() {
        service = new PayrollBatchCalculationAttemptService(payrollBatchRepository, attemptRepository, recipientRepository,
                applicationUserRepository, employeeRepository);

        batch = new PayrollBatch("BATCH-2026-08", 8, 2026, "2026-2027");
        ReflectionTestUtils.setField(batch, "id", 100L);
        batch.setStatus(PayrollBatchStatus.DRAFT);

        Department dept = new Department("ENG", "Engineering");
        Designation desg = new Designation("Manager");
        actor = new Employee("EMP-900", "Actor", "One", "actor@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(actor, "id", 900L);

        when(payrollBatchRepository.lockForUpdate(100L)).thenReturn(Optional.of(batch));
        when(employeeRepository.findById(900L)).thenReturn(Optional.of(actor));
        when(attemptRepository.existsByPayrollBatch_IdAndStatusIn(any(), any())).thenReturn(false);
        when(applicationUserRepository.findActiveUsersByRoleCode(any())).thenReturn(List.of());
    }

    @Test
    void claim_onDraftBatch_doesNotRequireConfirmRerun_targetsCurrentRunVersion() {
        PayrollBatchCalculationAttempt attempt = service.claim(100L, 900L, false, null, null);

        assertThat(attempt.getTargetRunVersion()).isEqualTo(1);
        assertThat(attempt.getStatus()).isEqualTo(PayrollBatchCalculationAttemptStatus.INITIATED);
        verify(attemptRepository).save(any());
    }

    @Test
    void claim_onAlreadyCalculatedBatch_withoutConfirmRerun_throws() {
        batch.setStatus(PayrollBatchStatus.CALCULATED);

        assertThatThrownBy(() -> service.claim(100L, 900L, false, null, null))
                .isInstanceOf(RerunConfirmationRequiredException.class);
    }

    @Test
    void claim_onAlreadyCalculatedBatch_withShortReason_throws() {
        batch.setStatus(PayrollBatchStatus.CALCULATED);

        assertThatThrownBy(() -> service.claim(100L, 900L, true, "short", null))
                .isInstanceOf(RerunConfirmationRequiredException.class);
    }

    @Test
    void claim_onAlreadyCalculatedBatch_withConfirmAndReason_bumpsTargetRunVersion() {
        batch.setStatus(PayrollBatchStatus.CALCULATED);
        batch.setRunVersion(1);

        PayrollBatchCalculationAttempt attempt = service.claim(100L, 900L, true, "genuine recalculation needed", null);

        assertThat(attempt.getTargetRunVersion()).isEqualTo(2);
    }

    @Test
    void claim_whileAnotherAttemptIsLive_throwsCalculationInProgress() {
        when(attemptRepository.existsByPayrollBatch_IdAndStatusIn(any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.claim(100L, 900L, false, null, null))
                .isInstanceOf(CalculationInProgressException.class);
    }

    @Test
    void claim_withIdempotencyKeyMatchingAnExistingAttempt_returnsThatAttempt_withoutClaimingAgain() {
        PayrollBatchCalculationAttempt existing = new PayrollBatchCalculationAttempt(batch, 1, actor, java.time.Instant.now(), "key-123");
        existing.setStatus(PayrollBatchCalculationAttemptStatus.COMPLETED);
        when(attemptRepository.findByPayrollBatch_IdAndIdempotencyKey(100L, "key-123")).thenReturn(Optional.of(existing));

        PayrollBatchCalculationAttempt result = service.claim(100L, 900L, false, null, "key-123");

        assertThat(result).isSameAs(existing);
        verify(attemptRepository, org.mockito.Mockito.never()).save(any());
        verify(payrollBatchRepository, org.mockito.Mockito.never()).lockForUpdate(any());
    }

    @Test
    void claim_resolvesRecipients_dedupedByNormalizedEmail() {
        Department dept = new Department("FIN", "Finance");
        Designation desg = new Designation("Admin");
        Employee emp1 = new Employee("EMP-801", "Fin", "Admin", "Shared@Example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(emp1, "id", 801L);
        Employee emp2 = new Employee("EMP-802", "Fin", "Admin2", "shared@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(emp2, "id", 802L);
        ApplicationUser user1 = new ApplicationUser(emp1, "u1");
        ReflectionTestUtils.setField(user1, "id", 1L);
        ApplicationUser user2 = new ApplicationUser(emp2, "u2");
        ReflectionTestUtils.setField(user2, "id", 2L);

        when(applicationUserRepository.findActiveUsersByRoleCode("FIN_ADMIN")).thenReturn(List.of(user1));
        when(applicationUserRepository.findActiveUsersByRoleCode("FIN_ADMIN_DISB")).thenReturn(List.of(user2));

        service.claim(100L, 900L, false, null, null);

        verify(recipientRepository, org.mockito.Mockito.times(1)).save(any());
    }
}
