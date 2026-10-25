package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ReportActivityLogResponse;
import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Payroll Workspace History & Audit tab's report-activity log (V244) - proves recordSuccess/
 * recordFailure actually persist the right metadata (never the report bytes themselves - there's
 * nothing to store bytes in, by construction) and that search()'s filters work. Deliberately NOT
 * @Transactional: ReportActivityLogService's record methods run in their own REQUIRES_NEW
 * transaction (by design - see that class's own javadoc, an audit entry must survive even if the
 * caller's surrounding transaction later rolls back), which means a REQUIRES_NEW call runs on a
 * genuinely separate DB connection that cannot see this test's own fixtures unless they are already
 * committed - exactly the same cross-transaction-visibility pitfall already hit and fixed for the
 * async dispatch orchestrator tests this session.
 */
@SpringBootTest
class ReportActivityLogServiceTest {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 900_000);

    @Autowired private ReportActivityLogService service;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PayrollBatchRepository payrollBatchRepository;

    private Employee actor;
    private PayrollBatch batchA;
    private PayrollBatch batchB;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        Department department = departmentRepository.save(new Department("RALOG" + n, "Report Activity Log Test Dept " + n));
        Designation designation = designationRepository.save(new Designation("Report Activity Log Test Officer " + n));
        String pan = "ZRLG" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        actor = employeeRepository.save(new Employee("EMP-RALOG-" + n, Salutation.MR, "Casey", "Doe", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFRALOG" + n,
                n + "@ralog.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), department, designation));
        batchA = payrollBatchRepository.save(new PayrollBatch("BATCH-RALOG-A" + n, 1, n, "2026-2027"));
        int n2 = SEQ.incrementAndGet();
        batchB = payrollBatchRepository.save(new PayrollBatch("BATCH-RALOG-B" + n2, 1, n2, "2026-2027"));
    }

    @Test
    void recordSuccess_persistsMetadataOnly_noReportBytesField() {
        service.recordSuccess(ReportActivityType.SALARY_SLIP_SINGLE, "2026-2027", 6, 2026,
                batchA.getId(), null, actor.getId(), "salary-slip-batch-" + batchA.getId() + "-employee-1.pdf");

        Page<ReportActivityLogResponse> page = service.search(null, batchA.getId(), null, null, null, PageRequest.of(0, 10));
        assertThat(page.getContent()).hasSize(1);
        ReportActivityLogResponse entry = page.getContent().get(0);
        assertThat(entry.reportType()).isEqualTo(ReportActivityType.SALARY_SLIP_SINGLE);
        assertThat(entry.batchId()).isEqualTo(batchA.getId());
        assertThat(entry.actorEmployeeId()).isEqualTo(actor.getId());
        assertThat(entry.outcome()).isEqualTo("SUCCESS");
        assertThat(entry.outputReference()).contains("salary-slip");
        assertThat(entry.failureDetail()).isNull();
    }

    @Test
    void recordFailure_persistsFailureDetailAndFailureOutcome() {
        service.recordFailure(ReportActivityType.SALARY_SLIP_SINGLE, "2026-2027", 6, 2026,
                batchA.getId(), null, actor.getId(), "Employee has no email address on file");

        Page<ReportActivityLogResponse> page = service.search(null, batchA.getId(), null, null, null, PageRequest.of(0, 10));
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).outcome()).isEqualTo("FAILURE");
        assertThat(page.getContent().get(0).failureDetail()).isEqualTo("Employee has no email address on file");
    }

    @Test
    void search_filtersByReportTypeBatchAndActor_independently() {
        service.recordSuccess(ReportActivityType.SALARY_REGISTER_EXPORT, "2026-2027", 6, 2026, batchA.getId(), null, actor.getId(), "a.csv");
        service.recordSuccess(ReportActivityType.STATUTORY_REPORT, "2026-2027", 7, 2026, batchB.getId(), null, actor.getId(), "b.xlsx");

        assertThat(service.search(ReportActivityType.SALARY_REGISTER_EXPORT, batchA.getId(), null, null, null, PageRequest.of(0, 10)).getContent()).hasSize(1);
        assertThat(service.search(null, batchB.getId(), null, null, null, PageRequest.of(0, 10)).getContent()).hasSize(1);
        assertThat(service.search(null, batchA.getId(), actor.getId(), null, null, PageRequest.of(0, 10)).getContent()).hasSize(1);
        assertThat(service.search(ReportActivityType.STATUTORY_REPORT, batchA.getId(), null, null, null, PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    @Test
    void search_filtersByDateRange() {
        service.recordSuccess(ReportActivityType.SALARY_SLIP_SINGLE, "2026-2027", 6, 2026, batchA.getId(), null, actor.getId(), "x.pdf");

        Instant farFuture = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant farPast = Instant.now().minus(1, ChronoUnit.DAYS);

        assertThat(service.search(null, batchA.getId(), null, farPast, farFuture, PageRequest.of(0, 10)).getContent()).hasSize(1);
        assertThat(service.search(null, batchA.getId(), null, farFuture, null, PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    @Test
    void recordSuccess_withANonExistentBatchId_resolvesBatchToNullInsteadOfFailing() {
        service.recordSuccess(ReportActivityType.SALARY_SLIP_SINGLE, "2026-2027", 6, 2026, 999_999_999L, null, actor.getId(), "x.pdf");

        Page<ReportActivityLogResponse> page = service.search(ReportActivityType.SALARY_SLIP_SINGLE, null, actor.getId(), null, null, PageRequest.of(0, 10));
        assertThat(page.getContent()).anySatisfy(e -> assertThat(e.batchId()).isNull());
    }
}
