package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CompositeDependentEntry;
import in.gov.jci.hrms.dto.EmployeeFamilyNomineeCompositeRequest;
import in.gov.jci.hrms.dto.EmployeeFamilyNomineeCompositeResponse;
import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PIMS Phase 2B-2 - Family & Nominee composite change requests (FN01-FN10). */
@SpringBootTest
@Transactional
class FamilyNomineeChangeRequestServiceTest {

    @Autowired private FamilyNomineeChangeRequestService changeRequestService;
    @Autowired private EmployeeFamilyNomineeCompositeService compositeService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employeeA;
    private Employee employeeB;
    private Employee hrOfficer;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("FAMTEST", "Family Test Dept"));
        Designation designation = designationRepository.save(new Designation("Family Test Officer"));
        employeeA = employeeRepository.save(new Employee("EMP-FAM-A", "Fam", "OwnerA", "famA@example.com",
                LocalDate.of(2015, 1, 1), department, designation));

        Employee pendingB = new Employee("EMP-FAM-B", "Fam", "OwnerB", "famB@example.com",
                LocalDate.of(2015, 1, 1), department, designation);
        pendingB.setCpfAcNo("CPF00008");
        pendingB.setPanNumber("HBCDE1234F");
        employeeB = employeeRepository.save(pendingB);

        Employee pendingHr = new Employee("EMP-FAM-HR", "Fam", "Reviewer", "famHr@example.com",
                LocalDate.of(2010, 1, 1), department, designation);
        pendingHr.setCpfAcNo("CPF00009");
        pendingHr.setPanNumber("IBCDE1234F");
        hrOfficer = employeeRepository.save(pendingHr);
    }

    private EmployeeFamilyNomineeCompositeRequest payloadWithOneDependent(String name) {
        CompositeDependentEntry father = new CompositeDependentEntry(
                "father-1", null, "Family Father", FamilyRelationshipType.FATHER, LocalDate.of(1960, 1, 1), Gender.MALE,
                false, false, false, null, false);
        CompositeDependentEntry dependent = new CompositeDependentEntry(
                "new-1", null, name, FamilyRelationshipType.SPOUSE, LocalDate.of(1990, 1, 1), Gender.FEMALE,
                true, true, false, null, false);
        return new EmployeeFamilyNomineeCompositeRequest(List.of(father, dependent), List.of(), List.of());
    }

    @Test // FN01/FN02 - the whole register travels as one composite payload; submission never mutates it
    void raise_doesNotMutateRegisterUntilApproved() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");

        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        assertThat(raised.status()).isEqualTo(PersonnelChangeRequestStatus.PENDING);
        assertThat(compositeService.get(employeeA.getId()).dependents()).isEmpty();
    }

    @Test // FN08 - approval applies the whole register exactly once, via the existing composite save() (its own validation, unchanged)
    void approve_appliesCompositeRegisterExactlyOnce() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        FamilyNomineeChangeRequestResponse approved = changeRequestService.approve(raised.id(), "Verified", hrOfficer.getId(), raised.version());

        assertThat(approved.status()).isEqualTo(PersonnelChangeRequestStatus.APPROVED);
        EmployeeFamilyNomineeCompositeResponse current = compositeService.get(employeeA.getId());
        assertThat(current.dependents()).hasSize(2);
        assertThat(current.dependents()).extracting(in.gov.jci.hrms.dto.DependentResponse::name).contains("Jane Doe");
    }

    @Test // FN07 - rejection never mutates the register
    void reject_doesNotMutateRegister() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        changeRequestService.reject(raised.id(), "Needs marriage certificate", hrOfficer.getId(), raised.version());

        assertThat(compositeService.get(employeeA.getId()).dependents()).isEmpty();
    }

    @Test // FN09 - staleness: the register changed (directly, by HR) after the request was raised
    void approve_staleUnderlyingRegister_isRejected() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        // Intervening direct HR edit after the request was raised.
        compositeService.save(employeeA.getId(), payloadWithOneDependent("Someone Else"));

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), "Verified", hrOfficer.getId(), raised.version()))
                .isInstanceOf(ConcurrencyConflictException.class);
    }

    @Test // FN04 - Employee A cannot view Employee B's request
    void getMine_anotherEmployeesRequest_isRejected_idorProtection() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        assertThatThrownBy(() -> changeRequestService.getMine(employeeB.getId(), raised.id()))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test // duplicate active request per employee blocked
    void raise_duplicatePending_isRejected() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        changeRequestService.raise(employeeA.getId(), request);

        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(),
                new FamilyNomineeChangeRequestCreateRequest(payloadWithOneDependent("Another"), "Second request")))
                .isInstanceOf(DuplicatePendingChangeRequestException.class);
    }

    @Test
    void withdraw_onlyFromPending_thenCannotBeApproved() {
        FamilyNomineeChangeRequestCreateRequest request = new FamilyNomineeChangeRequestCreateRequest(
                payloadWithOneDependent("Jane Doe"), "Adding spouse details");
        FamilyNomineeChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        FamilyNomineeChangeRequestResponse withdrawn = changeRequestService.withdraw(employeeA.getId(), raised.id());
        assertThat(withdrawn.status()).isEqualTo(PersonnelChangeRequestStatus.WITHDRAWN);

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), null, hrOfficer.getId(), withdrawn.version()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }
}
