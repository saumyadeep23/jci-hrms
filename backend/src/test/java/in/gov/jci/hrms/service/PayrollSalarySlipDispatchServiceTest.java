package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchRecipient;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchStatus;
import in.gov.jci.hrms.entity.PayrollSalarySlipRecipientStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchRecipientRepository;
import in.gov.jci.hrms.service.pdf.SalarySlipJasperReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Payroll Workspace Reports & Distribution tab: bulk salary-slip dispatch job/recipient bookkeeping,
 * now against the async rework (2026-10-18). SalarySlipJasperReportService and EmailService are both
 * mocked - this test proves the job/recipient status accounting, not PDF rendering or real mail
 * delivery. {@link #runDispatchLoop} simulates exactly what PayrollSalarySlipDispatchOrchestrator's
 * @Async methods do (markRunning -> processOneRecipient per pending id -> finalizeJob), synchronously
 * on the test thread, so these tests stay deterministic without waiting on a background executor; a
 * separate test proves the real @Async path actually works end to end.
 */
@SpringBootTest
@Transactional
class PayrollSalarySlipDispatchServiceTest {

    @Autowired private PayrollSalarySlipDispatchService dispatchService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    @Autowired private PayrollSalarySlipDispatchRecipientRepository recipientRepository;

    @MockBean private SalarySlipJasperReportService salarySlipJasperReportService;
    @MockBean private EmailService emailService;

    private Employee employeeA;
    private Employee employeeB;
    private PayrollBatch batch;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("SLIPDISP", "Salary Slip Dispatch Test Dept"));
        Designation designation = designationRepository.save(new Designation("Slip Dispatch Test Officer"));
        employeeA = employeeRepository.save(new Employee("EMP-SLIPDISP-A", Salutation.MR, "Alpha", "One", Gender.MALE,
                LocalDate.of(1988, 3, 10), MaritalStatus.SINGLE, "ZSLPA1234Q", "CPFSLIPDISPA",
                "alpha.one.slipdisp@example.com", "9000000001", LocalDate.of(2020, 1, 1), department, designation));
        employeeA.setOfficialEmail("alpha.official@example.com");
        employeeB = employeeRepository.save(new Employee("EMP-SLIPDISP-B", Salutation.MR, "Beta", "Two", Gender.MALE,
                LocalDate.of(1989, 4, 11), MaritalStatus.SINGLE, "ZSLPB1234Q", "CPFSLIPDISPB",
                "beta.two.slipdisp@example.com", "9000000002", LocalDate.of(2020, 1, 1), department, designation));

        batch = payrollBatchRepository.save(new PayrollBatch("BATCH-SLIPDISP-1", 7, 2026, "2026-2027"));
        payrollMonthlyRecordRepository.save(new PayrollMonthlyRecord(batch, employeeA, employeeA.getEmployeeCode(),
                7, 2026, "01", "MGR", "X", "IDA", 30));
        payrollMonthlyRecordRepository.save(new PayrollMonthlyRecord(batch, employeeB, employeeB.getEmployeeCode(),
                7, 2026, "01", "MGR", "X", "IDA", 30));
    }

    /** Simulates PayrollSalarySlipDispatchOrchestrator#processAsync, synchronously. */
    private PayrollSalarySlipDispatchJob runDispatchLoop(Long jobId) {
        dispatchService.markRunning(jobId);
        List<Long> pendingIds = recipientRepository.findByJob_IdAndStatus(jobId, PayrollSalarySlipRecipientStatus.PENDING)
                .stream().map(PayrollSalarySlipDispatchRecipient::getId).toList();
        for (Long id : pendingIds) {
            dispatchService.processOneRecipient(id);
        }
        return dispatchService.finalizeJob(jobId);
    }

    @Test
    void startDispatch_defaultsToEveryEmployeeInBatch_andMarksAllSent() {
        when(salarySlipJasperReportService.generateForBatchEmployee(eq(batch.getId()), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        assertThat(job.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.QUEUED);
        assertThat(job.getTotalRecipients()).isEqualTo(2);

        PayrollSalarySlipDispatchJob finished = runDispatchLoop(job.getId());

        assertThat(finished.getSentCount()).isEqualTo(2);
        assertThat(finished.getFailedCount()).isEqualTo(0);
        assertThat(finished.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.COMPLETED);
        assertThat(finished.getCompletedAt()).isNotNull();

        List<PayrollSalarySlipDispatchRecipient> recipients = recipientRepository.findByJob_Id(job.getId(), Pageable.unpaged()).getContent();
        assertThat(recipients).hasSize(2);
        assertThat(recipients).allSatisfy(r -> {
            assertThat(r.getStatus()).isEqualTo(PayrollSalarySlipRecipientStatus.SENT);
            assertThat(r.getAttachmentName()).isNotBlank();
        });
    }

    @Test
    void startDispatch_usesPersonalizedPayslipEmailTemplate() {
        when(salarySlipJasperReportService.generateForBatchEmployee(eq(batch.getId()), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), List.of(employeeA.getId()), null);
        runDispatchLoop(job.getId());

        verify(emailService).sendWithAttachment(
                eq("alpha.official@example.com"),
                eq("Payslip for July, 2026 - Alpha One"),
                eq("Dear Alpha One,\n\n"
                        + "Please find attached your payslip for the month of July, 2026.\n\n"
                        + "If you have any questions regarding your salary breakdown, taxes, or deductions, "
                        + "please feel free to reach out to the HR / Payroll department.\n\n"
                        + "Best regards,"),
                any(), any(), eq("application/pdf"));
    }

    @Test
    void startDispatch_emailSendThrows_marksRecipientFailedWithErrorMessage_jobFailsWhenNoneSent() {
        when(salarySlipJasperReportService.generateForBatchEmployee(eq(batch.getId()), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));
        doThrow(new RuntimeException("SMTP unreachable"))
                .when(emailService).sendWithAttachment(eq("alpha.official@example.com"), any(), any(), any(), any(), any());

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), List.of(employeeA.getId()), null);
        PayrollSalarySlipDispatchJob finished = runDispatchLoop(job.getId());

        assertThat(finished.getTotalRecipients()).isEqualTo(1);
        assertThat(finished.getSentCount()).isEqualTo(0);
        assertThat(finished.getFailedCount()).isEqualTo(1);
        assertThat(finished.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.FAILED);

        var recipient = recipientRepository.findByJob_Id(job.getId(), Pageable.unpaged()).getContent().get(0);
        assertThat(recipient.getStatus()).isEqualTo(PayrollSalarySlipRecipientStatus.FAILED);
        assertThat(recipient.getErrorMessage()).isEqualTo("SMTP unreachable");
        assertThat(recipient.getAttemptCount()).isEqualTo(1);
    }

    @Test
    void startDispatch_oneOfTwoFails_jobIsPartiallyCompleted() {
        when(salarySlipJasperReportService.generateForBatchEmployee(anyLong(), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));
        doThrow(new RuntimeException("Mailbox full"))
                .when(emailService).sendWithAttachment(eq("alpha.official@example.com"), any(), any(), any(), any(), any());

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        PayrollSalarySlipDispatchJob finished = runDispatchLoop(job.getId());

        assertThat(finished.getSentCount()).isEqualTo(1);
        assertThat(finished.getFailedCount()).isEqualTo(1);
        assertThat(finished.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.PARTIALLY_COMPLETED);
    }

    @Test
    void prepareRetry_reattemptsOnlyFailedRecipients_andSucceedsOnRetry() {
        when(salarySlipJasperReportService.generateForBatchEmployee(anyLong(), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));
        doThrow(new RuntimeException("Transient failure"))
                .when(emailService).sendWithAttachment(eq("alpha.official@example.com"), any(), any(), any(), any(), any());

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        PayrollSalarySlipDispatchJob firstPass = runDispatchLoop(job.getId());
        assertThat(firstPass.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.PARTIALLY_COMPLETED);

        org.mockito.Mockito.reset(emailService);
        List<Long> failedIds = dispatchService.prepareRetry(job.getId());
        assertThat(failedIds).hasSize(1);
        for (Long id : failedIds) {
            dispatchService.processOneRecipient(id);
        }
        PayrollSalarySlipDispatchJob retried = dispatchService.finalizeJob(job.getId());

        assertThat(retried.getFailedCount()).isEqualTo(0);
        assertThat(retried.getSentCount()).isEqualTo(2);
        assertThat(retried.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.COMPLETED);

        var recipients = recipientRepository.findByJob_Id(job.getId(), Pageable.unpaged()).getContent();
        assertThat(recipients).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(PayrollSalarySlipRecipientStatus.SENT));
        assertThat(recipients).anySatisfy(r -> assertThat(r.getAttemptCount()).isEqualTo(2));
    }

    @Test
    void prepareRetry_jobStillQueuedOrInProgress_throws() {
        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        assertThat(job.getStatus()).isEqualTo(PayrollSalarySlipDispatchStatus.QUEUED);

        assertThatThrownBy(() -> dispatchService.prepareRetry(job.getId())).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void startDispatch_duplicateActiveJobForSameBatch_throwsConflict() {
        dispatchService.startDispatch(batch.getId(), null, null); // leaves a QUEUED job behind - runDispatchLoop is never called

        assertThatThrownBy(() -> dispatchService.startDispatch(batch.getId(), null, null))
                .isInstanceOf(MasterDataConflictException.class);
    }

    @Test
    void startDispatch_afterPriorJobFinished_isAllowedAgain() {
        when(salarySlipJasperReportService.generateForBatchEmployee(anyLong(), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));

        PayrollSalarySlipDispatchJob first = dispatchService.startDispatch(batch.getId(), null, null);
        runDispatchLoop(first.getId());

        PayrollSalarySlipDispatchJob second = dispatchService.startDispatch(batch.getId(), null, null);
        assertThat(second.getId()).isNotEqualTo(first.getId());
    }

    @Test
    void renderErrorCsv_listsOnlyFailedRecipientsWithErrorMessageAndAttemptCount() {
        when(salarySlipJasperReportService.generateForBatchEmployee(anyLong(), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));
        doThrow(new RuntimeException("Bounced"))
                .when(emailService).sendWithAttachment(eq("alpha.official@example.com"), any(), any(), any(), any(), any());

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        runDispatchLoop(job.getId());
        String csv = new String(dispatchService.renderErrorCsv(job.getId()), StandardCharsets.UTF_8);

        assertThat(csv).contains("EMP-SLIPDISP-A");
        assertThat(csv).contains("Bounced");
        assertThat(csv).contains("1"); // attempt count column
        assertThat(csv).doesNotContain("EMP-SLIPDISP-B");
    }
}
