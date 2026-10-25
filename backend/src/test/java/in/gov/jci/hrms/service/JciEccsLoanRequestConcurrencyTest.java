package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.JciEccsLoanRequestApprovalRequest;
import in.gov.jci.hrms.dto.JciEccsLoanRequestResponse;
import in.gov.jci.hrms.dto.JciEccsNewLoanRequestSubmission;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRequestRepository;
import in.gov.jci.hrms.repository.JciEccsLoanScheduleRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real, genuinely concurrent (two OS threads, two separate transactions/connections) races against the
 * same JciEccsLoanRequest - proving {@code findByIdForUpdate}'s pessimistic row lock plus the PENDING-only
 * guard in {@code lockPending} actually serialize competing decisions rather than merely looking correct
 * in a single-threaded test. Deliberately NOT @Transactional at the class level, mirroring
 * CpfLoanConcurrencyTest's own javadoc: a Spring-managed test transaction binds to the main thread only,
 * so worker threads need their own real, committed connections.
 */
@SpringBootTest
class JciEccsLoanRequestConcurrencyTest {

    @Autowired private JciEccsLoanRequestService requestService;
    @Autowired private JciEccsLoanService loanService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private JciEccsMemberRepository memberRepository;
    @Autowired private JciEccsLoanRequestRepository loanRequestRepository;
    @Autowired private JciEccsLoanRepository loanRepository;
    @Autowired private JciEccsLoanScheduleRepository scheduleRepository;

    private Department department;
    private Designation designation;
    private Employee employee;
    private Employee reviewerA;
    private Employee reviewerB;

    @BeforeEach
    void setUp() {
        department = departmentRepository.save(new Department("JELRC", "JCIECCS Loan Request Concurrency Dept"));
        designation = designationRepository.save(new Designation("JCIECCS Loan Request Concurrency Officer"));

        employee = employeeRepository.save(new Employee("EMP-JELRC-1", Salutation.MR, "Racer", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "DDDDD4444D", "CPFJLRC1", "jelrc1@example.com", "9100000001",
                LocalDate.now().minusYears(5), department, designation));
        memberRepository.save(new JciEccsMember(employee.getId(), "JECCS-LRC-0001", LocalDate.now().minusYears(3), LocalDate.now().minusYears(3)));

        reviewerA = employeeRepository.save(new Employee("EMP-JELRC-RA", Salutation.MR, "Reviewer", "A", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "EEEEE5555E", "CPFJLRCA", "jelrca@example.com", "9100000002",
                LocalDate.now().minusYears(8), department, designation));
        reviewerB = employeeRepository.save(new Employee("EMP-JELRC-RB", Salutation.MR, "Reviewer", "B", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "FFFFF6666F", "CPFJLRCB", "jelrcb@example.com", "9100000003",
                LocalDate.now().minusYears(8), department, designation));
    }

    @AfterEach
    void tearDown() {
        attempt(() -> loanRequestRepository.findByEmployeeIdOrderBySubmittedAtDesc(employee.getId()).forEach(loanRequestRepository::delete));
        // A loan created by the "twoReviewers" test carries real jcieccs_loan_schedule child rows (no
        // cascade delete) - deleting the loan before them throws an FK violation that attempt() silently
        // swallows, leaving the loan (and therefore the member it references) undeleted for the next
        // test's setUp to collide with on membership_code's unique constraint.
        attempt(() -> loanService.listByEmployee(employee.getId())
                .forEach(l -> scheduleRepository.deleteAll(scheduleRepository.findByLoan_IdOrderByInstallmentNoAsc(l.id()))));
        attempt(() -> loanService.listByEmployee(employee.getId()).forEach(l -> loanRepository.deleteById(l.id())));
        attempt(() -> memberRepository.findByEmployeeId(employee.getId()).ifPresent(memberRepository::delete));
        attempt(() -> employeeRepository.delete(employee));
        attempt(() -> employeeRepository.delete(reviewerA));
        attempt(() -> employeeRepository.delete(reviewerB));
        attempt(() -> departmentRepository.delete(department));
        attempt(() -> designationRepository.delete(designation));
    }

    private void attempt(Runnable step) {
        try {
            step.run();
        } catch (Exception ignored) {
            // best-effort cleanup, mirroring CpfLoanConcurrencyTest's own convention
        }
    }

    /** Two different reviewers race to approve the SAME pending request - exactly one must succeed and
     * actually create a loan; the other must be cleanly rejected ("already APPROVED"), never silently
     * succeed a second time or create a second loan. */
    @Test
    void twoReviewers_simultaneouslyApprovingTheSameRequest_onlyOneSucceeds() throws Exception {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("120000"), 12, "Race test"));

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Object> byA = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return requestService.approve(request.id(), reviewerA.getId(), "reviewerA",
                            new JciEccsLoanRequestApprovalRequest(LocalDate.now(), "A approves", request.version()));
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            CompletableFuture<Object> byB = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return requestService.approve(request.id(), reviewerB.getId(), "reviewerB",
                            new JciEccsLoanRequestApprovalRequest(LocalDate.now(), "B approves", request.version()));
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            Object resultA = byA.get(20, TimeUnit.SECONDS);
            Object resultB = byB.get(20, TimeUnit.SECONDS);

            long successes = List.of(resultA, resultB).stream().filter(r -> r instanceof JciEccsLoanRequestResponse).count();
            long failures = List.of(resultA, resultB).stream().filter(r -> r instanceof BusinessRuleViolationException).count();
            assertThat(successes).isEqualTo(1);
            assertThat(failures).isEqualTo(1);

            assertThat(loanService.listByEmployee(employee.getId())).hasSize(1);
            assertThat(loanRequestRepository.findById(request.id()).orElseThrow().getStatus()).isEqualTo(JciEccsLoanRequestStatus.APPROVED);
        } finally {
            executor.shutdownNow();
        }
    }

    /** A reviewer approving and the applicant withdrawing race against each other - exactly one state
     * transition must win; the request must never end up executed AND withdrawn, and at most one loan is
     * ever created. */
    @Test
    void approvalAndWithdrawal_raceTheSameRequest_exactlyOneTransitionWins() throws Exception {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.EMERGENCY, new BigDecimal("30000"), 6, "Race test 2"));

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Object> approval = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return requestService.approve(request.id(), reviewerA.getId(), "reviewerA",
                            new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, request.version()));
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            CompletableFuture<Object> withdrawal = CompletableFuture.supplyAsync(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    return requestService.withdraw(request.id(), employee.getId(), request.version());
                } catch (Exception e) {
                    return e;
                }
            }, executor);

            Object approvalResult = approval.get(20, TimeUnit.SECONDS);
            Object withdrawalResult = withdrawal.get(20, TimeUnit.SECONDS);

            JciEccsLoanRequestStatus finalStatus = loanRequestRepository.findById(request.id()).orElseThrow().getStatus();
            assertThat(finalStatus).isIn(JciEccsLoanRequestStatus.APPROVED, JciEccsLoanRequestStatus.WITHDRAWN);

            if (finalStatus == JciEccsLoanRequestStatus.APPROVED) {
                assertThat(approvalResult).isInstanceOf(JciEccsLoanRequestResponse.class);
                assertThat(withdrawalResult).isInstanceOf(BusinessRuleViolationException.class);
                assertThat(loanService.listByEmployee(employee.getId())).hasSize(1);
            } else {
                assertThat(withdrawalResult).isInstanceOf(JciEccsLoanRequestResponse.class);
                assertThat(approvalResult).isInstanceOf(BusinessRuleViolationException.class);
                // The withdrawal won the race before execution - no loan must have been created.
                assertThat(loanService.listByEmployee(employee.getId())).isEmpty();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void approve_bySubmitterThemselves_evenWithReviewerRoleIntent_isRejected() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("40000"), 12, null));

        try {
            requestService.approve(request.id(), employee.getId(), "self",
                    new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, request.version()));
            org.junit.jupiter.api.Assertions.fail("expected AccessDeniedException");
        } catch (AccessDeniedException expected) {
            // expected
        }

        assertThat(loanRequestRepository.findById(request.id()).orElseThrow().getStatus()).isEqualTo(JciEccsLoanRequestStatus.PENDING);
        assertThat(loanService.listByEmployee(employee.getId())).isEmpty();
    }
}
