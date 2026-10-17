package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.PersonalFileSecurityIntakeRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Persists safe V137 admission evidence; no binary, extracted text, or filename is stored. */
@Service
public class PersonalFileSecurityIntakeService {
    private final PersonalFileSecurityIntakeRepository intakes; private final EntityManager entities; private final Clock clock;
    @Autowired
    public PersonalFileSecurityIntakeService(PersonalFileSecurityIntakeRepository intakes, EntityManager entities) { this(intakes, entities, Clock.systemUTC()); }
    PersonalFileSecurityIntakeService(PersonalFileSecurityIntakeRepository intakes, EntityManager entities, Clock clock) { this.intakes=intakes; this.entities=entities; this.clock=clock; }

    /** Terminal refusal evidence must survive the caller's business-rule rollback. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRefusal(UUID acknowledgementId, Long actorId, Long subjectId, Long sourceDocumentId, Long documentTypeId,
            SecurityAdmissionSource source, SecurityAdmissionResult result) {
        intakes.save(newIntake(acknowledgementId, actorId, subjectId, sourceDocumentId, documentTypeId, source, result));
    }

    /** Accepted evidence is committed atomically with its authoritative document. */
    @Transactional
    public void recordAdmission(UUID acknowledgementId, Long actorId, Long subjectId, Long sourceDocumentId, Long documentTypeId,
            SecurityAdmissionSource source, Long admittedDocumentId, SecurityAdmissionResult result) {
        PersonalFileSecurityIntake intake=newIntake(acknowledgementId, actorId, subjectId, sourceDocumentId, documentTypeId, source, result);
        intake.linkAdmittedDocument(entities.getReference(EmployeeDocument.class, admittedDocumentId));
        intakes.save(intake);
    }

    private PersonalFileSecurityIntake newIntake(UUID acknowledgementId, Long actorId, Long subjectId, Long sourceDocumentId,
            Long documentTypeId, SecurityAdmissionSource source, SecurityAdmissionResult result) {
        return new PersonalFileSecurityIntake(acknowledgementId, entities.getReference(Employee.class, actorId),
            entities.getReference(Employee.class, subjectId), sourceDocumentId==null?null:entities.getReference(EmployeeDocument.class, sourceDocumentId),
            entities.getReference(DocumentType.class, documentTypeId), source.name(), result.outcome().name(), result.reasonCode(),
            result.scanProvider(), result.scanEngineVersion(), result.redactionPolicyVersion(), Instant.now(clock));
    }
}
