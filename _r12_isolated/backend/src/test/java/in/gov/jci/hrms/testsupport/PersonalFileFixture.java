package in.gov.jci.hrms.testsupport;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.DocumentConfidentiality;
import in.gov.jci.hrms.entity.DocumentType;
import in.gov.jci.hrms.entity.DocumentVerificationStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDocument;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.test.util.ReflectionTestUtils;

/** Builds persisted-like personal-file documents for non-DB lifecycle tests. */
public final class PersonalFileFixture {
    private PersonalFileFixture() { }

    public static EmployeeDocument pendingDocument(long id, long version, Employee subject) {
        EmployeeDocument document = new EmployeeDocument(subject, DocumentCategory.OTHER, "Identity proof", "test/document.pdf");
        ReflectionTestUtils.setField(document, "id", id);
        ReflectionTestUtils.setField(document, "version", version);
        document.beginLogicalDocument(UUID.randomUUID(), 1, false);
        return document;
    }

    public static Employee employee(long id, String code) {
        Employee employee = new Employee(code, "Test", "Employee", code + "@example.test", LocalDate.of(2020, 1, 1), new Department("HR", "HR"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", id);
        return employee;
    }

    public static DocumentType type(long id, boolean versioningAllowed) {
        DocumentType type = new DocumentType("ID_PROOF" + id, "Identity proof", "IDENTITY", DocumentConfidentiality.RESTRICTED_HR);
        type.configure("Identity proof", "IDENTITY", "application/pdf", 1_000_000L, false, false, false, DocumentConfidentiality.RESTRICTED_HR, null);
        type.allowVersioning(versioningAllowed);
        ReflectionTestUtils.setField(type, "id", id);
        return type;
    }

    /**
     * One version of a logical chain in the given lifecycle state. {@code current} is honoured only for VERIFIED; a VERIFIED non-current member is marked SUPERSEDED.
     * {@code decider} is any employee other than the subject (server-owned decision fields).
     */
    public static EmployeeDocument version(long id, long entityVersion, Employee subject, DocumentType type, UUID chain, int number, DocumentVerificationStatus status, boolean current, Employee decider) {
        EmployeeDocument d = new EmployeeDocument(subject, DocumentCategory.OTHER, "Identity proof", "personal-file/" + subject.getId() + "/obj-" + id + ".pdf");
        ReflectionTestUtils.setField(d, "id", id);
        d.setMimeType("application/pdf");
        d.setFileSizeBytes(100L);
        d.govern(type, "doc-v" + number + ".pdf", "sha-" + id, DocumentConfidentiality.RESTRICTED_HR, null, null, null);
        d.beginLogicalDocument(chain, number, false);
        Instant now = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(id);
        if (status != DocumentVerificationStatus.PENDING) {
            d.decideVerification(status, decider, status == DocumentVerificationStatus.REJECTED ? "not legible" : "ok", now);
            if (status == DocumentVerificationStatus.VERIFIED && !current) {
                d.supersede(now);   // decideVerification made it current; supersession is the only legitimate way to clear it
            }
        }
        ReflectionTestUtils.setField(d, "version", entityVersion);
        return d;
    }
}
