package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.JciEccsLoanPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsLoanRequestApprovalRequest;
import in.gov.jci.hrms.dto.JciEccsLoanRequestResponse;
import in.gov.jci.hrms.dto.JciEccsNewLoanRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsRestructureRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsTopUpRequestSubmission;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.entity.JciEccsLoanRequestType;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.JciEccsLoanProductRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The employee self-service JCIECCS loan request/approval queue (merged Loans & Advances dashboard,
 * section 5) - submission never mutates jcieccs_loan, approval drives the real JciEccsLoanService/
 * JciEccsRestructureService (proving resultingLoanId actually points at a real, usable loan), and
 * cross-employee access is rejected rather than silently scoped.
 */
@SpringBootTest
@Transactional
class JciEccsLoanRequestServiceTest {

    @Autowired private JciEccsLoanRequestService requestService;
    @Autowired private JciEccsLoanService loanService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private JciEccsMemberRepository memberRepository;
    @Autowired private JciEccsLoanProductRepository loanProductRepository;

    private Employee employee;
    private Employee otherEmployee;
    private Employee reviewer;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("JELRQ", "JCIECCS Loan Request Test Dept"));
        Designation designation = designationRepository.save(new Designation("JCIECCS Loan Request Test Officer"));

        // The 7-arg Employee(...) convenience constructor hardcodes cpfAcNo="CPF00001"/pan="ABCDE1234F"
        // (see its own javadoc - built for single-employee fixtures), which collides on this test's own
        // active-cpfAcNo unique constraint once a second employee is created - the full constructor below
        // gives each of this test's three employees its own distinct values instead.
        employee = employeeRepository.save(new Employee("EMP-JELRQ-1", Salutation.MR, "Requester", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFJLRQ1", "jelrq1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        memberRepository.save(new JciEccsMember(employee.getId(), "JECCS-LRQ-0001", LocalDate.now().minusYears(3), LocalDate.now().minusYears(3)));

        otherEmployee = employeeRepository.save(new Employee("EMP-JELRQ-2", Salutation.MR, "Requester", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFJLRQ2", "jelrq2@example.com", "9000000002",
                LocalDate.now().minusYears(4), department, designation));
        memberRepository.save(new JciEccsMember(otherEmployee.getId(), "JECCS-LRQ-0002", LocalDate.now().minusYears(2), LocalDate.now().minusYears(2)));

        reviewer = employeeRepository.save(new Employee("EMP-JELRQ-R", Salutation.MR, "Reviewer", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFJLRQR", "jelrqr@example.com", "9000000003",
                LocalDate.now().minusYears(8), department, designation));
    }

    @Test
    void submitNewLoan_persistsPendingRequest_withNoLiveLoanCreated() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("120000"), 12, "Home repair"));

        assertThat(request.requestNo()).startsWith("JLR-");
        assertThat(request.status()).isEqualTo(JciEccsLoanRequestStatus.PENDING);
        assertThat(request.requestType()).isEqualTo(JciEccsLoanRequestType.NEW_LOAN);
        assertThat(request.resultingLoanId()).isNull();
        assertThat(loanService.listByEmployee(employee.getId())).isEmpty();
    }

    @Test
    void submitNewLoan_rejectsAmountAboveProductCeiling() {
        assertThatThrownBy(() -> requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("999999999"), 12, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ceiling");
    }

    @Test
    void submitNewLoan_rejectsASecondPendingRequestForTheSameProduct() {
        requestService.submitNewLoan(employee.getId(), new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("50000"), 12, null));

        assertThatThrownBy(() -> requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("60000"), 10, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("pending");
    }

    @Test
    void approve_bySubmitterThemselves_isRejectedEvenAsAnAdministrativeReviewer() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("50000"), 12, null));

        // The applicant acting as their own reviewer - must be rejected regardless of what administrative
        // authority they might separately hold (the @PreAuthorize gate alone cannot distinguish this).
        assertThatThrownBy(() -> requestService.approve(request.id(), employee.getId(), "self-reviewer",
                new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, request.version())))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> requestService.reject(request.id(), employee.getId(), null, request.version()))
                .isInstanceOf(AccessDeniedException.class);

        // Confirm it is genuinely untouched - still PENDING, not silently advanced by the failed attempts.
        assertThat(requestService.getById(request.id()).status()).isEqualTo(JciEccsLoanRequestStatus.PENDING);
    }

    @Test
    void approve_executesTheRealCreateLoan_andStampsResultingLoan() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("120000"), 12, "Home repair"));

        LocalDate effectiveDate = LocalDate.now();
        JciEccsLoanRequestResponse approved = requestService.approve(request.id(), reviewer.getId(), "reviewer",
                new JciEccsLoanRequestApprovalRequest(effectiveDate, "Looks good", request.version()));

        assertThat(approved.status()).isEqualTo(JciEccsLoanRequestStatus.APPROVED);
        assertThat(approved.resultingLoanId()).isNotNull();
        assertThat(approved.reviewedByEmployeeId()).isEqualTo(reviewer.getId());

        var loans = loanService.listByEmployee(employee.getId());
        assertThat(loans).hasSize(1);
        assertThat(loans.get(0).id()).isEqualTo(approved.resultingLoanId());
        assertThat(loans.get(0).sanctionedAmount()).isEqualByComparingTo("120000");
    }

    @Test
    void approve_anAlreadyDecidedRequest_throws() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("50000"), 12, null));
        requestService.reject(request.id(), reviewer.getId(), "Not needed", request.version());

        assertThatThrownBy(() -> requestService.approve(request.id(), reviewer.getId(), "reviewer",
                new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("REJECTED");
    }

    @Test
    void approve_afterTheProductWasDeactivatedSinceSubmission_isRejected_notSilentlyExecuted() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("80000"), 12, null));

        // Policy changes between submission and approval - the product this request was submitted
        // against is deactivated (e.g. the loan scheme is suspended). Approval must re-check this live,
        // not silently execute against the applicant's now-stale eligibility.
        var product = loanProductRepository.findByProductCode(JciEccsLoanProductCode.TERM).orElseThrow();
        var originalMax = product.getMaxAmount();
        var originalTenure = product.getMaxTenureMonths();
        var originalTopup = product.isTopupAllowed();
        var originalTopupPct = product.getTopupMinRepaidPct();
        product.revise(originalMax, originalTenure, originalTopup, originalTopupPct, false);
        loanProductRepository.save(product);

        assertThatThrownBy(() -> requestService.approve(request.id(), reviewer.getId(), "reviewer",
                new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, request.version())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not active");

        assertThat(requestService.getById(request.id()).status()).isEqualTo(JciEccsLoanRequestStatus.PENDING);
        assertThat(loanService.listByEmployee(employee.getId())).isEmpty();
    }

    @Test
    void approve_afterTheAmountCeilingWasLoweredSinceSubmission_isRejected_notSilentlyExecuted() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("450000"), 12, null));

        var product = loanProductRepository.findByProductCode(JciEccsLoanProductCode.TERM).orElseThrow();
        product.revise(new BigDecimal("100000"), product.getMaxTenureMonths(), product.isTopupAllowed(), product.getTopupMinRepaidPct(), true);
        loanProductRepository.save(product);

        assertThatThrownBy(() -> requestService.approve(request.id(), reviewer.getId(), "reviewer",
                new JciEccsLoanRequestApprovalRequest(LocalDate.now(), null, request.version())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ceiling");

        assertThat(requestService.getById(request.id()).status()).isEqualTo(JciEccsLoanRequestStatus.PENDING);
    }

    @Test
    void withdraw_byAnotherEmployee_isRejected() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("50000"), 12, null));

        assertThatThrownBy(() -> requestService.withdraw(request.id(), otherEmployee.getId(), request.version()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void withdraw_byTheOwner_succeeds() {
        JciEccsLoanRequestResponse request = requestService.submitNewLoan(employee.getId(),
                new JciEccsNewLoanRequestSubmission(JciEccsLoanProductCode.TERM, new BigDecimal("50000"), 12, null));

        JciEccsLoanRequestResponse withdrawn = requestService.withdraw(request.id(), employee.getId(), request.version());
        assertThat(withdrawn.status()).isEqualTo(JciEccsLoanRequestStatus.WITHDRAWN);
    }

    @Test
    void submitRestructure_onAnotherEmployeesLoan_isRejected() {
        var loan = loanService.createLoan(new in.gov.jci.hrms.dto.JciEccsLoanCreateRequest(employee.getEmployeeCode(),
                JciEccsLoanProductCode.TERM, new BigDecimal("120000"), 12, LocalDate.now(), LocalDate.now(), LocalDate.now()),
                employee.getId(), "tester");

        assertThatThrownBy(() -> requestService.submitRestructure(otherEmployee.getId(),
                new JciEccsRestructureRequestSubmission(loan.id(), 18, "Lower EMI")))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void submitTopUp_belowTheSixtyPercentRepaidThreshold_isIneligibleInPreviewAndRejectedOnSubmit() {
        var loan = loanService.createLoan(new in.gov.jci.hrms.dto.JciEccsLoanCreateRequest(employee.getEmployeeCode(),
                JciEccsLoanProductCode.TERM, new BigDecimal("120000"), 12, LocalDate.now(), LocalDate.now(), LocalDate.now()),
                employee.getId(), "tester");

        JciEccsLoanPreviewResponse preview = requestService.previewTopUp(employee.getId(), loan.id(), new BigDecimal("10000"), 12);
        assertThat(preview.eligible()).isFalse();
        assertThat(preview.ineligibilityReason()).contains("60.00%");

        assertThatThrownBy(() -> requestService.submitTopUp(employee.getId(),
                new JciEccsTopUpRequestSubmission(loan.id(), new BigDecimal("10000"), 12, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("60.00%");
    }

    @Test
    void previewNewLoan_computesTheSameStandardInstallmentTheRealServiceWouldUse() {
        JciEccsLoanPreviewResponse preview = requestService.previewNewLoan(employee.getId(), JciEccsLoanProductCode.TERM,
                new BigDecimal("120000"), 12);

        assertThat(preview.eligible()).isTrue();
        assertThat(preview.standardInstallment()).isEqualTo(10000);
        assertThat(preview.installments()).hasSize(12);
        assertThat(preview.installments().get(11).closingPrincipal()).isEqualByComparingTo("0.00");
    }

    @Test
    void previewNewLoan_rejectsAnAmountAboveTheProductCeiling() {
        JciEccsLoanPreviewResponse preview = requestService.previewNewLoan(employee.getId(), JciEccsLoanProductCode.TERM,
                new BigDecimal("999999999"), 12);

        assertThat(preview.eligible()).isFalse();
        assertThat(preview.ineligibilityReason()).contains("ceiling");
    }
}
