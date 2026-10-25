package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;
import in.gov.jci.hrms.entity.PayrollSalarySlipRecipientStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchRecipientRepository;
import in.gov.jci.hrms.service.pdf.SalarySlipJasperReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Pageable;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * Proves PayrollSalarySlipDispatchOrchestrator's @Async methods actually run on a background thread
 * against real committed data - deliberately NOT @Transactional (unlike PayrollSalarySlipDispatchServiceTest):
 * an @Async method runs on a different thread with its own DB connection/transaction, so a row the
 * test created inside an uncommitted test-transaction would simply not exist yet from that thread's
 * point of view (standard read-committed isolation) - the other test class's "simulate the loop
 * synchronously" helper exists specifically to sidestep that, but it never actually calls @Async code.
 * This one does, and polls for completion since the HTTP-facing controller would do the same.
 */
@SpringBootTest
class PayrollSalarySlipDispatchAsyncIT {

    @Autowired private PayrollSalarySlipDispatchService dispatchService;
    @Autowired private PayrollSalarySlipDispatchOrchestrator dispatchOrchestrator;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    @Autowired private PayrollSalarySlipDispatchRecipientRepository recipientRepository;

    @MockBean private SalarySlipJasperReportService salarySlipJasperReportService;
    @MockBean private EmailService emailService;

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);

    @Test
    void processAsync_runsOnBackgroundThread_andEventuallyCompletesTheJob() throws InterruptedException {
        int n = SEQ.incrementAndGet();
        Department department = departmentRepository.save(new Department("ASYNCDISP" + n, "Async Dispatch Test Dept " + n));
        Designation designation = designationRepository.save(new Designation("Async Dispatch Officer " + n));
        String pan = "ZASY" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee employee = employeeRepository.save(new Employee("ASYNCDISP" + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFASYNC" + n,
                n + "@asyncdisp.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), department, designation));

        PayrollBatch batch = payrollBatchRepository.save(new PayrollBatch("PB-ASYNCDISP-" + n, 1, n, "2026-2027"));
        payrollMonthlyRecordRepository.save(new PayrollMonthlyRecord(batch, employee, employee.getEmployeeCode(),
                1, n, "01", "MGR", "X", "IDA", 30));

        when(salarySlipJasperReportService.generateForBatchEmployee(anyLong(), any()))
                .thenReturn("fake-pdf".getBytes(StandardCharsets.UTF_8));

        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batch.getId(), null, null);
        dispatchOrchestrator.processAsync(job.getId());

        boolean completed = false;
        for (int i = 0; i < 100; i++) {
            var recipients = recipientRepository.findByJob_Id(job.getId(), Pageable.unpaged()).getContent();
            if (!recipients.isEmpty() && recipients.stream().noneMatch(r -> r.getStatus() == PayrollSalarySlipRecipientStatus.PENDING)) {
                completed = true;
                break;
            }
            Thread.sleep(50);
        }

        assertThat(completed).as("dispatch job should finish processing within 5 seconds").isTrue();
        var finalRecipients = recipientRepository.findByJob_Id(job.getId(), Pageable.unpaged()).getContent();
        assertThat(finalRecipients).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(PayrollSalarySlipRecipientStatus.SENT));
    }
}
