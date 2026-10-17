package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.QualificationChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.QualificationChangeRequestResponse;
import in.gov.jci.hrms.dto.QualificationRequest;
import in.gov.jci.hrms.dto.QualificationResponse;
import in.gov.jci.hrms.entity.CourseType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.entity.QualificationChangeRequestType;
import in.gov.jci.hrms.entity.QualificationLevel;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PIMS Phase 2B-2 - Qualification ADD/CORRECT change requests (Q01-Q08). */
@SpringBootTest
@Transactional
class QualificationChangeRequestServiceTest {

    @Autowired private QualificationChangeRequestService changeRequestService;
    @Autowired private EmployeeQualificationService qualificationService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employeeA;
    private Employee employeeB;
    private Employee hrOfficer;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("QUALTEST", "Qualification Test Dept"));
        Designation designation = designationRepository.save(new Designation("Qualification Test Officer"));
        employeeA = employeeRepository.save(new Employee("EMP-QUAL-A", "Qual", "OwnerA", "qualA@example.com",
                LocalDate.of(2015, 1, 1), department, designation));

        Employee pendingB = new Employee("EMP-QUAL-B", "Qual", "OwnerB", "qualB@example.com",
                LocalDate.of(2015, 1, 1), department, designation);
        pendingB.setCpfAcNo("CPF00006");
        pendingB.setPanNumber("FBCDE1234F");
        employeeB = employeeRepository.save(pendingB);

        Employee pendingHr = new Employee("EMP-QUAL-HR", "Qual", "Reviewer", "qualHr@example.com",
                LocalDate.of(2010, 1, 1), department, designation);
        pendingHr.setCpfAcNo("CPF00007");
        pendingHr.setPanNumber("GBCDE1234F");
        hrOfficer = employeeRepository.save(pendingHr);
    }

    private QualificationRequest payload(String degreeTitle) {
        return new QualificationRequest(QualificationLevel.GRADUATION, degreeTitle, null, "Calcutta University",
                "St. Xavier's College", 2010, null, null, CourseType.FULL_TIME, false, null);
    }

    @Test // Q01/Q02 - ADD never establishes an authoritative/verified qualification on submission
    void raiseAdd_doesNotCreateQualificationUntilApproved() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.ADD, null, payload("B.Sc. Physics"), "Missing from my record", null, null);

        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        assertThat(raised.status()).isEqualTo(PersonnelChangeRequestStatus.PENDING);
        assertThat(qualificationService.listByEmployee(employeeA.getId())).isEmpty();
    }

    @Test // Q04 - approval of ADD creates exactly one new, unverified qualification
    void approveAdd_createsUnverifiedQualification() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.ADD, null, payload("B.Sc. Physics"), "Missing from my record", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        QualificationChangeRequestResponse approved = changeRequestService.approve(raised.id(), "Certificate verified", hrOfficer.getId(), raised.version());

        assertThat(approved.status()).isEqualTo(PersonnelChangeRequestStatus.APPROVED);
        var quals = qualificationService.listByEmployee(employeeA.getId());
        assertThat(quals).hasSize(1);
        assertThat(quals.get(0).degreeTitle()).isEqualTo("B.Sc. Physics");
        assertThat(quals.get(0).verified()).isFalse(); // Q02: not automatically authoritative/verified
    }

    @Test // Q05 - rejection never creates a qualification
    void rejectAdd_doesNotCreateQualification() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.ADD, null, payload("B.Sc. Physics"), "Missing from my record", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        changeRequestService.reject(raised.id(), "Insufficient evidence", hrOfficer.getId(), raised.version());

        assertThat(qualificationService.listByEmployee(employeeA.getId())).isEmpty();
    }

    @Test // Q01/Q06 - CORRECT applies to and validates against the existing qualification, with staleness protection
    void approveCorrect_appliesChangeAndResetsVerificationIfPreviouslyVerified() {
        QualificationResponse existing = qualificationService.create(employeeA.getId(), payload("B.Sc. Physics"));
        qualificationService.verify(employeeA.getId(), existing.id(), "HR Officer");

        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.CORRECT, existing.id(), payload("B.Sc. Physics (Honours)"), "Title was recorded incorrectly", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        changeRequestService.approve(raised.id(), "Verified against certificate", hrOfficer.getId(), raised.version());

        var updated = qualificationService.listByEmployee(employeeA.getId()).get(0);
        assertThat(updated.degreeTitle()).isEqualTo("B.Sc. Physics (Honours)");
        assertThat(updated.verified()).isFalse(); // content changed - prior verification no longer carried forward
    }

    @Test // Q06 - stale CORRECT request (qualification changed after submission) is rejected
    void approveCorrect_staleUnderlyingQualification_isRejected() {
        QualificationResponse existing = qualificationService.create(employeeA.getId(), payload("B.Sc. Physics"));
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.CORRECT, existing.id(), payload("B.Sc. Physics (Honours)"), "Title was recorded incorrectly", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        // Intervening direct HR edit after the request was raised.
        qualificationService.update(employeeA.getId(), existing.id(), payload("B.Sc. Chemistry"));

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), "Verified", hrOfficer.getId(), raised.version()))
                .isInstanceOf(ConcurrencyConflictException.class);
    }

    @Test // Q07/Q08 - BOLA: Employee B cannot raise a CORRECT request against Employee A's qualification
    void raiseCorrect_anotherEmployeesQualification_isRejected() {
        QualificationResponse existing = qualificationService.create(employeeA.getId(), payload("B.Sc. Physics"));
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.CORRECT, existing.id(), payload("B.Sc. Physics (Honours)"), "Not mine to fix", null, null);

        assertThatThrownBy(() -> changeRequestService.raise(employeeB.getId(), request))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test // Q07 - Employee A cannot view Employee B's request
    void getMine_anotherEmployeesRequest_isRejected_idorProtection() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.ADD, null, payload("B.Sc. Physics"), "Missing from my record", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        assertThatThrownBy(() -> changeRequestService.getMine(employeeB.getId(), raised.id()))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void raiseCorrect_withoutExistingId_isRejected() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.CORRECT, null, payload("B.Sc. Physics"), "Missing id", null, null);

        assertThatThrownBy(() -> changeRequestService.raise(employeeA.getId(), request))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void withdraw_onlyFromPending_thenCannotBeApproved() {
        QualificationChangeRequestCreateRequest request = new QualificationChangeRequestCreateRequest(
                QualificationChangeRequestType.ADD, null, payload("B.Sc. Physics"), "Missing from my record", null, null);
        QualificationChangeRequestResponse raised = changeRequestService.raise(employeeA.getId(), request);

        QualificationChangeRequestResponse withdrawn = changeRequestService.withdraw(employeeA.getId(), raised.id());
        assertThat(withdrawn.status()).isEqualTo(PersonnelChangeRequestStatus.WITHDRAWN);

        assertThatThrownBy(() -> changeRequestService.approve(raised.id(), null, hrOfficer.getId(), withdrawn.version()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }
}
