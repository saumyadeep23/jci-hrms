package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import in.gov.jci.hrms.entity.MedicalDocumentExtractionStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MED-2: proves the ownership-scoping fix the pre-existing, disabled MedicalClaimController's own
 * Javadoc calls out as a VAPT-flagged defect (any authenticated EMPLOYEE could read/create another
 * employee's medical claim) - here, the new portal service must refuse cross-employee access.
 */
@SpringBootTest
@Transactional
class MedicalClaimPortalServiceTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 fake-pdf-bytes-for-test".getBytes();

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private EmployeeDependentRepository dependentRepository;

    private Employee employee;
    private Employee otherEmployee;

    @BeforeEach
    void setUp() {
        Department department = departmentRepository.save(new Department("MCPT", "Medical Claim Portal Test Dept"));
        Designation designation = designationRepository.save(new Designation("Medical Claim Portal Test Officer"));

        employee = employeeRepository.save(new Employee("EMP-MCPT-1", Salutation.MR, "Claimant", "One", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMCPT1", "mcpt1@example.com", "9000000001",
                LocalDate.now().minusYears(5), department, designation));
        otherEmployee = employeeRepository.save(new Employee("EMP-MCPT-2", Salutation.MR, "Claimant", "Two", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "BBBBB2222B", "CPFMCPT2", "mcpt2@example.com", "9000000002",
                LocalDate.now().minusYears(5), department, designation));
    }

    @Test
    void createDraftGeneratesClaimNumberAndOwnsIt() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));

        assertThat(draft.claimNumber()).startsWith("MED-");
        assertThat(draft.employeeCode()).isEqualTo(employee.getEmployeeCode());
        assertThat(draft.status().name()).isEqualTo("DRAFT");
    }

    @Test
    void deleteOwnEmptyDraftHidesItAndBlocksFurtherAccess() {
        var draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        portalService.deleteDraft(draft.id(), employee.getEmployeeCode());
        assertThat(portalService.listOwn(employee.getEmployeeCode())).isEmpty();
        assertThatThrownBy(() -> portalService.getOwn(draft.id(), employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void anotherEmployeeCannotDeleteDraft() {
        var draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        assertThatThrownBy(() -> portalService.deleteDraft(draft.id(), otherEmployee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class);
        assertThat(portalService.listOwn(employee.getEmployeeCode())).hasSize(1);
    }

    @Test
    void submittedAndReturnedHistoricalClaimsCannotBeDeleted() {
        var draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        var entity = portalService.requireOwnedClaim(draft.id(), employee.getEmployeeCode());
        for (var status : in.gov.jci.hrms.entity.ReimbursementClaimStatus.values()) {
            if (status == in.gov.jci.hrms.entity.ReimbursementClaimStatus.DRAFT) continue;
            entity.setStatus(status);
            assertThatThrownBy(() -> portalService.deleteDraft(draft.id(), employee.getEmployeeCode()))
                    .isInstanceOf(BusinessRuleViolationException.class);
        }
        entity.setStatus(in.gov.jci.hrms.entity.ReimbursementClaimStatus.DRAFT);
        entity.setCurrentVersion(1);
        assertThatThrownBy(() -> portalService.deleteDraft(draft.id(), employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Previously submitted");
    }

    @Test
    void employeeCannotViewAnotherEmployeesClaim() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));

        assertThatThrownBy(() -> portalService.getOwn(draft.id(), otherEmployee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not found for employee " + otherEmployee.getEmployeeCode());
    }

    @Test
    void listOwnNeverReturnsAnotherEmployeesClaims() {
        portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        portalService.createDraft(otherEmployee.getEmployeeCode(), new MedicalClaimDraftRequest(null));

        List<MedicalClaimResponse> ownClaims = portalService.listOwn(employee.getEmployeeCode());
        assertThat(ownClaims).hasSize(1);
        assertThat(ownClaims.get(0).employeeCode()).isEqualTo(employee.getEmployeeCode());
    }

    @Test
    void draftCannotBeCreatedAgainstAnotherEmployeesDependent() {
        EmployeeDependent otherDependent = dependentRepository.save(
                new EmployeeDependent(otherEmployee, "Not My Spouse", FamilyRelationshipType.SPOUSE, true, true));

        assertThatThrownBy(() -> portalService.createDraft(employee.getEmployeeCode(),
                new MedicalClaimDraftRequest(otherDependent.getId())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong to employee");
    }

    @Test
    void uploadAlwaysRecordsExtractionUnavailableAndRequiresManualIdentification() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        MockMultipartFile file = new MockMultipartFile("file", "receipt.pdf", "application/pdf", PDF_BYTES);

        MedicalClaimDocumentResponse uploaded = documentService.upload(
                draft.id(), employee.getEmployeeCode(), "CONSULTATION_RECEIPT", null, null, file);

        assertThat(uploaded.extractionStatus()).isEqualTo(MedicalDocumentExtractionStatus.UNAVAILABLE);
        assertThat(uploaded.extractionReasonCode()).isEqualTo("EXTRACTION_PROVIDER_UNAVAILABLE");
        assertThat(uploaded.extractedAmount()).isNull();
        assertThat(uploaded.identificationStatus()).isEqualTo("PENDING_IDENTIFICATION");
    }

    @Test
    void anotherEmployeeCannotUploadToSomeoneElsesClaim() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        MockMultipartFile file = new MockMultipartFile("file", "receipt.pdf", "application/pdf", PDF_BYTES);

        assertThatThrownBy(() -> documentService.upload(
                draft.id(), otherEmployee.getEmployeeCode(), "CONSULTATION_RECEIPT", null, null, file))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void identifyUpdatesEmployeeFieldsWithoutTouchingExtractionProvenance() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        MockMultipartFile file = new MockMultipartFile("file", "invoice.pdf", "application/pdf", PDF_BYTES);
        MedicalClaimDocumentResponse uploaded = documentService.upload(
                draft.id(), employee.getEmployeeCode(), "PHARMACY_INVOICE", 1, 1, file);

        MedicalClaimDocumentResponse identified = documentService.identify(draft.id(), uploaded.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.PHARMACY_INVOICE, 1, 1,
                        "Demo Pharmacy", LocalDate.of(2026, 10, 11), "DEMO-P032", new java.math.BigDecimal("2952.00")));

        assertThat(identified.identificationStatus()).isEqualTo("IDENTIFIED");
        assertThat(identified.providerName()).isEqualTo("Demo Pharmacy");
        assertThat(identified.invoiceNumber()).isEqualTo("DEMO-P032");
        assertThat(identified.extractionStatus()).isEqualTo(MedicalDocumentExtractionStatus.UNAVAILABLE);
        assertThat(identified.extractedProviderName()).isNull();
    }

    @Test
    void documentsCannotBeRemovedOnceClaimLeavesDraft() {
        MedicalClaimResponse draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        MockMultipartFile file = new MockMultipartFile("file", "receipt.pdf", "application/pdf", PDF_BYTES);
        MedicalClaimDocumentResponse uploaded = documentService.upload(
                draft.id(), employee.getEmployeeCode(), "PRESCRIPTION", null, null, file);

        portalService.requireOwnedClaim(draft.id(), employee.getEmployeeCode()).setStatus(
                in.gov.jci.hrms.entity.ReimbursementClaimStatus.SUBMITTED);

        assertThatThrownBy(() -> documentService.remove(draft.id(), uploaded.id(), employee.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }
}
