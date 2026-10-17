package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.DocumentType;
import java.util.UUID;
public record SecurityAdmissionRequest(Long actorEmployeeId, Long subjectEmployeeId, DocumentType documentType,
 SecurityAdmissionSource source, UUID correlationId, byte[] content, String declaredMimeType, String safeFilename) { }
