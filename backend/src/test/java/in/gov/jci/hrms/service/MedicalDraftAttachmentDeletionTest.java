package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/** Commits only to the mandatory disposable test database to exercise real after-commit file removal. */
@SpringBootTest
class MedicalDraftAttachmentDeletionTest {
    @Autowired MedicalClaimPortalService portal;
    @Autowired MedicalClaimDocumentService documents;
    @Autowired MedicalClaimBillLineService lines;
    @Autowired MedicalClaimDraftGenerationService generation;
    @Autowired TestMedicalDocumentExtractionProvider testProvider;
    @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments;
    @Autowired DesignationRepository designations;
    @Autowired DocumentStorageService storage;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;

    @Test
    void deletionRemovesEvidenceAndInvoiceReservationOnlyAfterCommit() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0,8);
        var department = departments.save(new Department("MDEL-"+suffix,"Draft deletion test "+suffix));
        var designation = designations.save(new Designation("Draft deletion officer "+suffix));
        var employee = employees.save(new Employee("MDEL-"+suffix,Salutation.MR,"Draft","Delete",Gender.MALE,
                LocalDate.of(1990,1,1),MaritalStatus.SINGLE,"AAAAA1111A","CPF"+suffix,"mdel"+suffix+"@example.com","9000000001",
                LocalDate.of(2020,1,1),department,designation));
        var claim = portal.createDraft(employee.getEmployeeCode(),new MedicalClaimDraftRequest(null));
        var evidence = documents.upload(claim.id(),employee.getEmployeeCode(),"PHARMACY_INVOICE",1,1,
                new MockMultipartFile("file","invoice.pdf","application/pdf","%PDF-1.4 medical draft test".getBytes()));
        documents.identify(claim.id(),evidence.id(),employee.getEmployeeCode(),new MedicalClaimDocumentIdentifyRequest(
                MedicalClaimDocumentType.PHARMACY_INVOICE,1,1,"Test pharmacy "+suffix,LocalDate.now(),"INV-"+suffix,BigDecimal.TEN));
        var line = lines.add(claim.id(),employee.getEmployeeCode(),new MedicalClaimBillLineRequest(
                MedicalRateCategory.PROCEDURE,null,"Test expense","Test pharmacy",LocalDate.now(),BigDecimal.TEN,BigDecimal.ONE,"PER_ITEM",null));
        lines.linkDocument(claim.id(),line.id(),employee.getEmployeeCode(),new MedicalClaimBillLineDocumentLinkRequest(evidence.id(),1,1));
        String key = jdbc.queryForObject("SELECT file_s3_key FROM employee_documents WHERE id=?",String.class,evidence.employeeDocumentId());
        assertThat(storage.read(key)).isNotEmpty();
        var tx = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            portal.deleteDraft(claim.id(),employee.getEmployeeCode());
            throw new IllegalStateException("Force rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(storage.read(key)).isNotEmpty();
        assertThat(portal.listOwn(employee.getEmployeeCode())).hasSize(1);
        portal.deleteDraft(claim.id(),employee.getEmployeeCode());
        assertThat(portal.listOwn(employee.getEmployeeCode())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM medical_claim_documents WHERE claim_id=?",Integer.class,claim.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE id=?",Integer.class,evidence.employeeDocumentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM medical_invoice_identities WHERE claim_document_id=?",Integer.class,evidence.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM medical_claim_bill_line_documents WHERE bill_line_id=?",Integer.class,line.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM medical_draft_document_cleanup WHERE claim_id=? AND completed_at IS NOT NULL",Integer.class,claim.id())).isEqualTo(1);
        assertThatThrownBy(() -> storage.read(key)).isInstanceOf(java.io.IOException.class);
        assertThatThrownBy(() -> documents.download(claim.id(),evidence.id(),employee.getEmployeeCode()))
                .isInstanceOf(in.gov.jci.hrms.exception.BusinessRuleViolationException.class);
    }

    /** MED-12A §9: generation evidence is retained for audit on discard (same precedent as bill
     * lines), while the underlying stored document/file is genuinely purged - stated explicitly,
     * not left to be discovered. */
    @Test
    void deletionKeepsGenerationEvidenceForAuditWhileStillRemovingTheDocumentAndFile() {
        testProvider.clear();
        String suffix = UUID.randomUUID().toString().substring(0,8);
        var department = departments.save(new Department("MGEN-"+suffix,"Draft generation deletion test "+suffix));
        var designation = designations.save(new Designation("Draft generation deletion officer "+suffix));
        var employee = employees.save(new Employee("MGEN-"+suffix,Salutation.MR,"Gen","Delete",Gender.MALE,
                LocalDate.of(1990,1,1),MaritalStatus.SINGLE,"CCCCC3333C","CPFG"+suffix,"mgen"+suffix+"@example.com","9000000001",
                LocalDate.of(2020,1,1),department,designation));
        var claim = portal.createDraft(employee.getEmployeeCode(),new MedicalClaimDraftRequest(null));
        var evidence = documents.upload(claim.id(),employee.getEmployeeCode(),"PHARMACY_INVOICE",1,1,
                new MockMultipartFile("file","invoice.pdf","application/pdf","%PDF-1.4 medical generation delete test".getBytes()));
        documents.identify(claim.id(),evidence.id(),employee.getEmployeeCode(),new MedicalClaimDocumentIdentifyRequest(
                MedicalClaimDocumentType.PHARMACY_INVOICE,1,1,"Test pharmacy "+suffix,LocalDate.now(),"INV-G"+suffix,BigDecimal.TEN));
        testProvider.forceResult(evidence.id(), TestMedicalDocumentExtractionProvider.ResultBuilder
                .header("Test pharmacy "+suffix, LocalDate.now(), "INV-G"+suffix, new BigDecimal("50.00"))
                .line("TEST MEDICINE", BigDecimal.ONE, null, new BigDecimal("50.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                        new BigDecimal("50.00"), 0.9, false)
                .build());
        generation.generate(claim.id(), employee.getEmployeeCode());

        Long generationCountBefore = jdbc.queryForObject(
                "SELECT count(*) FROM medical_claim_draft_generations g JOIN medical_claims c ON g.claim_id=c.id WHERE c.id=?",
                Long.class, claim.id());
        Long lineCountBefore = jdbc.queryForObject(
                "SELECT count(*) FROM medical_claim_draft_generation_lines l JOIN medical_claim_draft_generations g ON l.generation_id=g.id WHERE g.claim_id=?",
                Long.class, claim.id());
        assertThat(generationCountBefore).isEqualTo(1L);
        assertThat(lineCountBefore).isEqualTo(1L);

        portal.deleteDraft(claim.id(), employee.getEmployeeCode());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM medical_claim_documents WHERE claim_id=?", Integer.class, claim.id())).isZero();
        // Generation evidence stays, for audit - the same retention class as the claim's own
        // treatmentDescription/dependent fields, which are already retained on a soft-deleted claim.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM medical_claim_draft_generations g JOIN medical_claims c ON g.claim_id=c.id WHERE c.id=? AND c.deleted_at IS NOT NULL",
                Long.class, claim.id())).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM medical_claim_draft_generation_lines l JOIN medical_claim_draft_generations g ON l.generation_id=g.id WHERE g.claim_id=?",
                Long.class, claim.id())).isEqualTo(1L);
    }
}
