package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import in.gov.jci.hrms.entity.Salutation;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Closes gap #2 from the Medical Bill Workspace remediation task: proves ACTUAL uploaded bytes,
 * the real MIME type, and the identified page range reach {@link MedicalDocumentExtractionProvider}
 * - both from the upload-time preview extraction and from the MED-12A generation pipeline -
 * instead of the null placeholders the pre-remediation code passed.
 */
@SpringBootTest
@Transactional
class MedicalDocumentExtractionAdapterTest {

    private static final byte[] PDF_BYTES = "%PDF-1.4 a genuinely real payload, not a null placeholder".getBytes();

    @Autowired private MedicalClaimPortalService portalService;
    @Autowired private MedicalClaimDocumentService documentService;
    @Autowired private MedicalClaimDraftGenerationService generationService;
    @Autowired private TestMedicalDocumentExtractionProvider testProvider;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;

    private Employee employee;

    @BeforeEach
    void setUp() {
        testProvider.clear();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Department department = departmentRepository.save(new Department("MXT-" + suffix, "Extraction Adapter Test " + suffix));
        Designation designation = designationRepository.save(new Designation("Extraction Adapter Officer " + suffix));
        employee = employeeRepository.save(new Employee("MXT-" + suffix, Salutation.MR, "Adapter", "Employee", Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, "AAAAA1111A", "CPFMXT" + suffix, "mxt" + suffix + "@example.com",
                "9000000001", LocalDate.of(2020, 1, 1), department, designation));
    }

    @Test
    void uploadTimeExtractionReceivesRealBytesAndMimeTypeNotNulls() {
        var draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        var uploaded = documentService.upload(draft.id(), employee.getEmployeeCode(), "PHARMACY_INVOICE", 3, 4,
                new MockMultipartFile("file", "invoice.pdf", "application/pdf", PDF_BYTES));

        var request = testProvider.lastRequestFor(uploaded.id());
        assertThat(request).isNotNull();
        assertThat(request.fileBytes()).isEqualTo(PDF_BYTES);
        assertThat(request.mimeType()).isEqualTo("application/pdf");
        assertThat(request.pageStart()).isEqualTo(3);
        assertThat(request.pageEnd()).isEqualTo(4);
    }

    @Test
    void generationPipelineAlsoReceivesRealBytesAndPageRangePerDocument() {
        var draft = portalService.createDraft(employee.getEmployeeCode(), new MedicalClaimDraftRequest(null));
        var uploaded = documentService.upload(draft.id(), employee.getEmployeeCode(), "DIAGNOSTIC_INVOICE", 1, 2,
                new MockMultipartFile("file", "lab.pdf", "application/pdf", PDF_BYTES));
        documentService.identify(draft.id(), uploaded.id(), employee.getEmployeeCode(),
                new MedicalClaimDocumentIdentifyRequest(MedicalClaimDocumentType.DIAGNOSTIC_INVOICE, 1, 2, "Lab", LocalDate.now(), "INV-X", BigDecimal.TEN));

        generationService.generate(draft.id(), employee.getEmployeeCode());

        var request = testProvider.lastRequestFor(uploaded.id());
        assertThat(request.fileBytes()).isEqualTo(PDF_BYTES);
        assertThat(request.mimeType()).isEqualTo("application/pdf");
        assertThat(request.pageStart()).isEqualTo(1);
        assertThat(request.pageEnd()).isEqualTo(2);
        assertThat(request.documentType()).isEqualTo("DIAGNOSTIC_INVOICE");
    }
}
