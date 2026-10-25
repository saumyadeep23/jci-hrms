package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DocumentUploadResponse;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import in.gov.jci.hrms.entity.EmployeeCeaClaimDocument;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeCeaClaimDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeCeaClaimRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CeaClaimDocumentServiceTest {

    @Mock private EmployeeCeaClaimRepository claimRepository;
    @Mock private EmployeeCeaClaimDocumentRepository documentRepository;
    @Mock private EmployeeDocumentRepository employeeDocumentRepository;
    @Mock private DocumentUploadService uploadService;
    @Mock private DocumentStorageService storageService;

    private CeaClaimDocumentService service;
    private Employee employee;
    private EmployeeCeaClaim claim;

    @BeforeEach
    void setUp() {
        service = new CeaClaimDocumentService(claimRepository, documentRepository, employeeDocumentRepository, uploadService, storageService);

        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com", LocalDate.of(1990, 1, 1),
                new Department("ENG", "Engineering"), new Designation("Manager"));
        ReflectionTestUtils.setField(employee, "id", 1L);

        EmployeeDependent dependent = new EmployeeDependent(employee, "Junior Rao", FamilyRelationshipType.SON, true, false);
        ReflectionTestUtils.setField(dependent, "id", 10L);

        claim = new EmployeeCeaClaim("CEA/1", employee, dependent, "2026-2027", CeaClaimType.CEA, "ABC School", "V",
                LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31), new BigDecimal("30000.00"), new BigDecimal("28125.00"));
        ReflectionTestUtils.setField(claim, "id", 100L);

        when(uploadService.upload(any(), eq(UploadCategory.CEA_CLAIM_DOCUMENT)))
                .thenReturn(new DocumentUploadResponse("documents/2026/10/key.pdf", UploadCategory.CEA_CLAIM_DOCUMENT,
                        "certificate.pdf", "application/pdf", 5L, Instant.now()));
        when(employeeDocumentRepository.saveAndFlush(any(EmployeeDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(documentRepository.save(any(EmployeeCeaClaimDocument.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void attach_validDocumentType_createsLinkRow() {
        var file = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        EmployeeCeaClaimDocument doc = service.attach(claim, employee, "SCHOOL_CERTIFICATE", file);

        assertThat(doc.getDocumentType()).isEqualTo("SCHOOL_CERTIFICATE");
        assertThat(doc.getClaim()).isEqualTo(claim);
        assertThat(doc.getUploadedBy()).isEqualTo(employee);

        ArgumentCaptor<EmployeeDocument> captor = ArgumentCaptor.forClass(EmployeeDocument.class);
        verify(employeeDocumentRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getFileS3Key()).isEqualTo("documents/2026/10/key.pdf");
    }

    @Test
    void attach_invalidDocumentType_throws() {
        var file = new MockMultipartFile("files", "certificate.pdf", "application/pdf", "dummy".getBytes());

        assertThatThrownBy(() -> service.attach(claim, employee, "NOT_A_REAL_TYPE", file))
                .isInstanceOf(BusinessRuleViolationException.class);
    }
}
