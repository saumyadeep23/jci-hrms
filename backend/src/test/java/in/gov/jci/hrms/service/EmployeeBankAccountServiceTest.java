package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BankAccountChangeRequestSubmission;
import in.gov.jci.hrms.dto.EmployeeBankAccountRequest;
import in.gov.jci.hrms.dto.EmployeeBankAccountResponse;
import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.util.BankAccountMasking;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import in.gov.jci.hrms.dto.IfscLookupResponse;
import static org.mockito.Mockito.when;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PIMS Phase 2B-2 - closes the confirmed unrestricted-ESS-bank-change
 * defect. Covers BANK03-20 (the service-layer-testable subset; BOLA/role
 * gating live at the @PreAuthorize layer, see the report's own note on
 * BANK09/BANK16 verification method).
 */
@SpringBootTest
@Transactional
class EmployeeBankAccountServiceTest {

    @Autowired private EmployeeBankAccountService bankAccountService;
    @MockBean private IfscLookupService ifscLookupService;
    @Autowired private EmployeeBankAccountRepository bankAccountRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employeeA;
    private Employee hrOfficer;

    @BeforeEach
    void setUp() {
        when(ifscLookupService.lookup("SBIN0001234"))
                .thenReturn(new IfscLookupResponse("SBIN0001234", true, "SBI", "MG Road", null));
        Department department = departmentRepository.save(new Department("BANKTEST", "Bank Test Dept"));
        Designation designation = designationRepository.save(new Designation("Bank Test Officer"));
        employeeA = employeeRepository.save(new Employee("EMP-BANK-A", "Bank", "OwnerA", "bankA@example.com",
                LocalDate.of(2015, 1, 1), department, designation));
        Employee pendingHr = new Employee("EMP-BANK-HR", "Bank", "Reviewer", "bankHr@example.com",
                LocalDate.of(2010, 1, 1), department, designation);
        pendingHr.setCpfAcNo("CPF00004");
        pendingHr.setPanNumber("DBCDE1234F");
        hrOfficer = employeeRepository.save(pendingHr);
    }

    private BankAccountChangeRequestSubmission submission(String accountNumber, String reason) {
        return new BankAccountChangeRequestSubmission("SBI", "MG Road", accountNumber, accountNumber, "SBIN0001234", null, reason);
    }

    // ---------------------------------------------------------------------------------------------- BANK03/04/05/20: submission never becomes authoritative

    @Test // BANK03/BANK04
    void submitChangeRequest_createsPendingNonPrimaryRow() {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));

        assertThat(created.status()).isEqualTo(BankAccountStatus.PENDING_VERIFICATION);
        assertThat(created.primaryDisbursal()).isFalse();
    }

    @Test // BANK05/BANK20 - Payroll's own query never sees a pending request as the ACTIVE primary account
    void submitChangeRequest_neverBecomesThePayrollDisbursementSource() {
        EmployeeBankAccountRequest original = new EmployeeBankAccountRequest("HDFC", "Park Street", "99990000111122", "99990000111122", "HDFC0005678", null);
        EmployeeBankAccountResponse originalAccount = bankAccountService.addAccount(employeeA.getId(), original);

        bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));

        var activeForPayroll = bankAccountRepository.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(employeeA.getId(), BankAccountStatus.ACTIVE);
        assertThat(activeForPayroll).isPresent();
        assertThat(activeForPayroll.get().getId()).isEqualTo(originalAccount.id()); // still the OLD account, not the pending one
    }

    @Test // BANK13
    void submitChangeRequest_duplicatePending_isRejected() {
        bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "First request"));

        assertThatThrownBy(() -> bankAccountService.submitChangeRequest(employeeA.getId(), submission("55556666777788", "Second request")))
                .isInstanceOf(DuplicatePendingChangeRequestException.class);
    }

    // ---------------------------------------------------------------------------------------------- BANK07/08/10/11: maker/checker + apply-exactly-once

    @Test // BANK07/BANK08 - scrutiny then approval by a DIFFERENT actor succeeds
    void scrutinizeThenApprove_byDifferentActors_succeeds() {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        EmployeeBankAccountResponse scrutinized = bankAccountService.scrutinize(created.id(), "Documents look fine", hrOfficer.getId(), created.version());

        Employee pendingApprover = new Employee("EMP-BANK-HR2", "Bank", "Approver", "bankHr2@example.com",
                LocalDate.of(2010, 1, 1), employeeA.getDepartment(), employeeA.getDesignation());
        pendingApprover.setCpfAcNo("CPF00005");
        pendingApprover.setPanNumber("EBCDE1234F");
        Employee approver = employeeRepository.save(pendingApprover);

        EmployeeBankAccountResponse approved = bankAccountService.approve(created.id(), "Verified", approver.getId(), scrutinized.version());

        assertThat(approved.status()).isEqualTo(BankAccountStatus.ACTIVE);
        assertThat(approved.primaryDisbursal()).isTrue();
    }

    @Test // maker != checker: the SAME actor cannot scrutinize and then approve
    void scrutinizeThenApprove_bySameActor_isRejected() {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        EmployeeBankAccountResponse scrutinized = bankAccountService.scrutinize(created.id(), "Looks fine", hrOfficer.getId(), created.version());

        assertThatThrownBy(() -> bankAccountService.approve(created.id(), "Verified", hrOfficer.getId(), scrutinized.version()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test // BANK10 - approval archives the prior account and applies exactly once
    void approve_archivesOldAccountAndActivatesNew() {
        EmployeeBankAccountRequest original = new EmployeeBankAccountRequest("HDFC", "Park Street", "99990000111122", "99990000111122", "HDFC0005678", null);
        EmployeeBankAccountResponse originalAccount = bankAccountService.addAccount(employeeA.getId(), original);

        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        bankAccountService.approve(created.id(), "Verified", hrOfficer.getId(), created.version());

        var accounts = bankAccountService.listByEmployee(employeeA.getId());
        var newActive = accounts.stream().filter(a -> a.id().equals(created.id())).findFirst().orElseThrow();
        var oldOne = accounts.stream().filter(a -> a.id().equals(originalAccount.id())).findFirst().orElseThrow();

        assertThat(newActive.status()).isEqualTo(BankAccountStatus.ACTIVE);
        assertThat(newActive.primaryDisbursal()).isTrue();
        assertThat(oldOne.status()).isEqualTo(BankAccountStatus.HISTORICAL);
        assertThat(oldOne.primaryDisbursal()).isFalse();
    }

    @Test // BANK11 - rejection never touches the authoritative account
    void reject_leavesAccountUnchanged() {
        EmployeeBankAccountRequest original = new EmployeeBankAccountRequest("HDFC", "Park Street", "99990000111122", "99990000111122", "HDFC0005678", null);
        EmployeeBankAccountResponse originalAccount = bankAccountService.addAccount(employeeA.getId(), original);

        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        EmployeeBankAccountResponse rejected = bankAccountService.reject(created.id(), "Cancelled cheque unreadable", hrOfficer.getId(), created.version());

        assertThat(rejected.status()).isEqualTo(BankAccountStatus.REJECTED);
        var activeForPayroll = bankAccountRepository.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(employeeA.getId(), BankAccountStatus.ACTIVE);
        assertThat(activeForPayroll).isPresent();
        assertThat(activeForPayroll.get().getId()).isEqualTo(originalAccount.id());
    }

    @Test // BANK15 - stale version on approve/reject is rejected
    void approve_staleVersion_isRejected() {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        long staleVersion = created.version() - 1 < 0 ? 999 : created.version() + 5; // guaranteed mismatch

        assertThatThrownBy(() -> bankAccountService.approve(created.id(), "Verified", hrOfficer.getId(), staleVersion))
                .isInstanceOf(ConcurrencyConflictException.class);
    }

    @Test
    void approve_notPending_isRejected() {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(employeeA.getId(), submission("11112222333344", "New salary account"));
        bankAccountService.reject(created.id(), "No", hrOfficer.getId(), created.version());

        assertThatThrownBy(() -> bankAccountService.approve(created.id(), "Late approval", hrOfficer.getId(), null))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---------------------------------------------------------------------------------------------- BANK18/19: masking

    @Test
    void maskAccountNumber_showsOnlyLastFourDigits() {
        assertThat(BankAccountMasking.maskAccountNumber("11112222333344")).isEqualTo("XXXXXXXXXX3344");
        assertThat(BankAccountMasking.maskAccountNumber("123")).isEqualTo("XXX");
        assertThat(BankAccountMasking.maskAccountNumber(null)).isNull();
    }
}
