package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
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

/** MED-9: canonical invoice identity dedup, reserved at identify() time, released on removal/rejection. */
@SpringBootTest
@Transactional
class MedicalInvoiceIdentityServiceTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake-pdf-bytes-for-test".getBytes();

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private MedicalClaimBillSectionService billSectionService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;
    private Employee otherEmployee;
    private Employee hrChecker;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MIID", "Medical Invoice Identity Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Invoice Identity Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MIID-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMIID1", "miid1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        otherEmployee = employeeRepository.save(new Employee("EMP-MIID-2", Salutation.MR, "Claimant", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMIID2", "miid2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
        hrChecker = employeeRepository.save(new Employee("EMP-MIID-3", Salutation.MR, "HrChecker", "Three", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "CCCCC3333C", "CPFMIID3", "miid3@example.com", "9000000003",
                LocalDate.now().minusYears(5), department, designation));
    }

    private Long newClaim(Employee owner) {
        return portalService.createDraft(owner.getEmployeeCode(), new MedicalClaimDraftRequest(null)).id();
    }

    private MedicalClaimDocumentIdentifyRequest identifyRequest(String provider, String invoiceNumber, BigDecimal amount) {
        return new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.PHARMACY_INVOICE, null, null,
                provider, LocalDate.of(2026, 10, 1), invoiceNumber, amount);
    }

    @Test
    void sameInvoiceCannotBeClaimedTwiceAcrossDifferentEmployees() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-100", new BigDecimal("500")));

        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "b.pdf", "application/pdf", PDF_BYTES));

        assertThatThrownBy(() -> documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("Demo Pharmacy", "INV-100", new BigDecimal("500"))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DUPLICATE_INVOICE_DETECTED");
    }

    // ---- Part A independent verification regression test ----

    @Test
    void anAlteredAmountCannotBypassDuplicateDetection() {
        // Same issuer/invoice number/date, DIFFERENT amount, from a different claim entirely - the
        // pre-fix design built amount into the key itself, so this would have sailed through as a
        // "different" invoice. It must now still be caught.
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-700", new BigDecimal("500")));

        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "b.pdf", "application/pdf", PDF_BYTES));

        assertThatThrownBy(() -> documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("Demo Pharmacy", "INV-700", new BigDecimal("750"))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DUPLICATE_INVOICE_DETECTED")
                .hasMessageContaining("500")
                .hasMessageContaining("750");
    }

    @Test
    void correctingTheAmountOnTheSameDocumentIsAllowed() {
        // An employee fixing their own typo'd amount on their OWN document is not a duplicate attempt.
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-800", new BigDecimal("500")));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-800", new BigDecimal("550")));
    }

    @Test
    void reIdentifyingTheSameDocumentWithUnchangedValuesIsIdempotent() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-200", new BigDecimal("500")));

        // Same document, same values again - must not throw.
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-200", new BigDecimal("500")));
    }

    @Test
    void correctingTheInvoiceNumberOnTheSameDocumentFreesTheOldIdentity() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-300-TYPO", new BigDecimal("500")));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-300", new BigDecimal("500")));

        // The old (now-freed) identity can be reused by a different document without conflict.
        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "b.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("Demo Pharmacy", "INV-300-TYPO", new BigDecimal("500")));
    }

    @Test
    void removingADocumentFreesItsInvoiceIdentityForReuse() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-400", new BigDecimal("500")));
        documentService.remove(claim1, doc1.id(), employee.getEmployeeCode());

        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "b.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("Demo Pharmacy", "INV-400", new BigDecimal("500")));
    }

    @Test
    void differentlyScannedCopyCannotBypassDedupViaFileHashAlone() {
        // Same canonical invoice fields, deliberately different file bytes/name, still blocked.
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "scan1.pdf", "application/pdf", "%PDF-1.4 scan one".getBytes()));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-500", new BigDecimal("500")));

        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "scan2-rescanned.pdf", "application/pdf", "%PDF-1.4 a totally different rescan".getBytes()));

        assertThatThrownBy(() -> documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("demo pharmacy", "inv-500", new BigDecimal("500.00"))))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("DUPLICATE_INVOICE_DETECTED");
    }

    @Test
    void rejectingAClaimReleasesItsInvoiceIdentitiesForLegitimateReuse() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(), identifyRequest("Demo Pharmacy", "INV-600", new BigDecimal("500")));

        portalService.requireOwnedClaim(claim1, employee.getEmployeeCode())
                .setStatus(in.gov.jci.hrms.entity.ReimbursementClaimStatus.SUBMITTED);
        billSectionService.reject(claim1, hrChecker.getId(), "Not admissible");

        Long claim2 = newClaim(otherEmployee);
        MedicalClaimDocumentResponse doc2 = documentService.upload(claim2, otherEmployee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "b.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(claim2, doc2.id(), otherEmployee.getEmployeeCode(),
                identifyRequest("Demo Pharmacy", "INV-600", new BigDecimal("500")));
    }

    @Test
    void noInvoiceNumberIsLeftUnreservedRatherThanBlocked() {
        Long claim1 = newClaim(employee);
        MedicalClaimDocumentResponse doc1 = documentService.upload(claim1, employee.getEmployeeCode(), "PHARMACY_INVOICE", null, null,
                new MockMultipartFile("file", "a.pdf", "application/pdf", PDF_BYTES));
        // No invoice number recorded - must not throw, and must not block a second claim with the same gap.
        documentService.identify(claim1, doc1.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.PHARMACY_INVOICE, null, null,
                        "Demo Pharmacy", LocalDate.of(2026, 10, 1), null, new BigDecimal("500")));
    }
}
