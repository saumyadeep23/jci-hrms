package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.security.JwtRoleConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payroll Workspace Reports & Distribution tab: HTTP RBAC for PayrollSalarySlipDispatchController.
 * VIEW/PREPARE both carry a @rbac.hasPermission fallback, but HR_ADMIN_BILL specifically reaches
 * PAYROLL_PREPARE only via the hasAnyRole(...) branch of that SpEL string - role_permissions only
 * maps PAYROLL_PREPARE to HR_MAKER_BILL, not HR_ADMIN_BILL (confirmed by grepping
 * B117__authoritative_baseline.sql). A real login (LocalJwtMinter) bakes HR_ADMIN_BILL into the
 * issued JWT's own realm_access.roles claim, so hasAnyRole('HR_ADMIN_BILL') passes in production;
 * granting the role only via UserRoleAssignmentRepository (as TravelClaimFinanceApprovalSecurityIT
 * does for its own, differently-mapped roles) does NOT exercise that branch here, and a prior
 * version of this test silently never proved RBAC at all because it asserted only
 * is4xxClientError() - a genuine 403 Forbidden satisfies that just as well as a deliberate business
 * 4xx does. Fixed by using jwtWithRole() (a JWT realm_access.roles claim run through the app's own
 * JwtRoleConverter, exactly as PayrollBatchDisbursalSecurityIT's own jwtWithRole() does) and
 * asserting isOk() where the real expectation is "RBAC passes AND the business call succeeds".
 */
@SpringBootTest
@AutoConfigureMockMvc
class PayrollSalarySlipDispatchSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);
    private static final String BASE = "/api/v1/payroll/batches";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private PayrollBatchRepository payrollBatchRepository;
    @Autowired private PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    @Autowired private ObjectMapper objectMapper;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("PSSD-D" + n, "Payroll Salary Slip Dispatch Security Dept " + n));
        desig = designations.save(new Designation("PSSD Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZPSD" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("PSSD" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFPSSD" + n,
                n + "@pssd.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private RequestPostProcessor jwtWithNoRole(Employee e) {
        return jwt().jwt(j -> j.subject("pssd-" + e.getId()).claim("employee_id", e.getId()));
    }

    private RequestPostProcessor jwtWithRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("pssd-" + e.getId()).claim("employee_id", e.getId())
                        .claim("realm_access", Map.of("roles", List.of(roleCode))))
                .authorities(new JwtRoleConverter());
    }

    private PayrollBatch freshBatch(String tag) {
        int n = SEQ.incrementAndGet();
        PayrollBatch batch = new PayrollBatch("PB-PSSD-" + tag + n, 1, n, "2026-2027");
        batch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        return payrollBatchRepository.save(batch);
    }

    private PayrollBatch batchWithOneEmployee(String tag) {
        PayrollBatch batch = freshBatch(tag);
        Employee recipient = freshEmployee(tag + "REC");
        payrollMonthlyRecordRepository.save(new PayrollMonthlyRecord(batch, recipient, recipient.getEmployeeCode(),
                batch.getSalMonth(), batch.getSalYear(), "01", "MGR", "X", "IDA", 30));
        return batch;
    }

    @Test
    void noRole_cannotViewOrStartDispatch() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        PayrollBatch batch = freshBatch("NOACC");

        mvc.perform(get(BASE + "/" + batch.getId() + "/employees/999/salary-slip.pdf").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/start").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canStartDispatch() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB");
        PayrollBatch batch = batchWithOneEmployee("HAB");

        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/start").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isOk());
    }

    @Test
    void startingASecondDispatchForTheSameBatchWhileOneIsActive_returns409() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB2");
        PayrollBatch batch = batchWithOneEmployee("HAB2");

        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/start").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isOk());
        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/start").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isConflict());
    }

    @Test
    void noRole_cannotRetry() throws Exception {
        Employee noAccess = freshEmployee("NOACC2");
        PayrollBatch batch = freshBatch("NOACC2");

        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/999/retry-failed").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/999/retry").with(jwtWithNoRole(noAccess)))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_retryingAJobThatIsStillQueued_isRejectedAsABusinessErrorNotSilentlyAccepted() throws Exception {
        Employee hrAdminBill = freshEmployee("HAB3");
        PayrollBatch batch = batchWithOneEmployee("HAB3");

        String startResponse = mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/start").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long jobId = objectMapper.readTree(startResponse).get("id").asLong();

        // The job is still QUEUED/IN_PROGRESS (async processing may not have even started yet) - not FAILED/
        // PARTIALLY_COMPLETED - so retry must be rejected with a business error, never silently accepted.
        // is4xxClientError() is deliberately broad here (RBAC already passed above, proven by the 200) -
        // the point of this assertion is "not silently 200", not pinning the exact business status code.
        mvc.perform(post(BASE + "/" + batch.getId() + "/salary-slip-dispatch/" + jobId + "/retry-failed").with(jwtWithRole(hrAdminBill, "HR_ADMIN_BILL")))
                .andExpect(status().is4xxClientError());
    }
}
