package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineDocumentLinkRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MED-3: itemized bill lines - ownership, DRAFT-only editing, running-total recomputation, document linking. */
@SpringBootTest
@Transactional
class MedicalClaimBillLineServiceTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake-pdf-bytes-for-test".getBytes();

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimBillLineService billLineService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Employee otherEmployee;
    private Long claimId;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCBT", "Medical Claim Bill Line Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Bill Line Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCBT-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCBT1", "mcbt1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        otherEmployee = employeeRepository.save(new Employee("EMP-MCBT-2", Salutation.MR, "Claimant", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCBT2", "mcbt2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));

        claimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
    }

    private MedicalClaimBillLineRequest request(String itemName, BigDecimal amount) {
        return new MedicalClaimBillLineRequest(MedicalRateCategory.CONSULTATION, "CONS-GEN", itemName,
                "Demo Clinic", LocalDate.of(2026, 10, 1), amount, BigDecimal.ONE, "VISIT", null);
    }

    @Test
    void addingLinesRecomputesClaimTotal() {
        billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation 1", new BigDecimal("500")));
        billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation 2", new BigDecimal("300")));

        MedicalClaimResponse claim = portalService.getOwn(claimId, employee.getEmployeeCode());
        assertThat(claim.totalClaimedAmount()).isEqualByComparingTo("800");
    }

    @Test
    void updatingALineRecomputesClaimTotal() {
        MedicalClaimBillLineResponse line = billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("500")));
        billLineService.update(claimId, line.id(), employee.getEmployeeCode(), request("Consultation", new BigDecimal("750")));

        MedicalClaimResponse claim = portalService.getOwn(claimId, employee.getEmployeeCode());
        assertThat(claim.totalClaimedAmount()).isEqualByComparingTo("750");
    }

    @Test
    void removingALineRecomputesClaimTotal() {
        MedicalClaimBillLineResponse line = billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("500")));
        billLineService.add(claimId, employee.getEmployeeCode(), request("Pathology", new BigDecimal("200")));

        billLineService.remove(claimId, line.id(), employee.getEmployeeCode());

        MedicalClaimResponse claim = portalService.getOwn(claimId, employee.getEmployeeCode());
        assertThat(claim.totalClaimedAmount()).isEqualByComparingTo("200");
    }

    @Test
    void anotherEmployeeCannotAddALineToSomeoneElsesClaim() {
        assertThatThrownBy(() -> billLineService.add(claimId, otherEmployee.getEmployeeCode(), request("Consultation", new BigDecimal("500"))))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void negativeClaimedAmountIsRejected() {
        assertThatThrownBy(() -> billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("-1"))))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void linkingADocumentFromAnotherClaimIsRejected() {
        Long otherClaimId = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
        MedicalClaimDocumentResponse doc = documentService.upload(otherClaimId, employee.getEmployeeCode(), "CONSULTATION_RECEIPT", null, null,
                new MockMultipartFile("file", "receipt.pdf", "application/pdf", PDF_BYTES));
        MedicalClaimBillLineResponse line = billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("500")));

        assertThatThrownBy(() -> billLineService.linkDocument(claimId, line.id(), employee.getEmployeeCode(),
                new MedicalClaimBillLineDocumentLinkRequest(doc.id(), null, null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void linkingADocumentFromTheSameClaimSucceedsAndCanBeUnlinked() {
        MedicalClaimDocumentResponse doc = documentService.upload(claimId, employee.getEmployeeCode(), "CONSULTATION_RECEIPT", 1, 1,
                new MockMultipartFile("file", "receipt.pdf", "application/pdf", PDF_BYTES));
        MedicalClaimBillLineResponse line = billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("500")));

        MedicalClaimBillLineResponse linked = billLineService.linkDocument(claimId, line.id(), employee.getEmployeeCode(),
                new MedicalClaimBillLineDocumentLinkRequest(doc.id(), 1, 1));
        assertThat(linked.linkedDocuments()).hasSize(1);
        assertThat(linked.linkedDocuments().get(0).claimDocumentId()).isEqualTo(doc.id());

        MedicalClaimBillLineResponse unlinked = billLineService.unlinkDocument(
                claimId, line.id(), linked.linkedDocuments().get(0).id(), employee.getEmployeeCode());
        assertThat(unlinked.linkedDocuments()).isEmpty();
    }

    @Test
    void lineMutationIsBlockedOnceClaimLeavesDraft() {
        MedicalClaimBillLineResponse line = billLineService.add(claimId, employee.getEmployeeCode(), request("Consultation", new BigDecimal("500")));
        portalService.requireOwnedClaim(claimId, employee.getEmployeeCode())
                .setStatus(in.gov.jci.hrms.entity.ReimbursementClaimStatus.SUBMITTED);

        assertThatThrownBy(() -> billLineService.update(claimId, line.id(), employee.getEmployeeCode(), request("Consultation", new BigDecimal("600"))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }
}
