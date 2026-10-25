package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import in.gov.jci.hrms.entity.EmployeeCeaClaimDocument;

import java.time.Instant;

/** One evidence document linked to a CEA claim (V263). */
public record CeaClaimDocumentResponse(
        Long id,
        Long claimId,
        String documentType,
        Long employeeDocumentId,
        String originalFilename,
        String mimeType,
        Long fileSizeBytes,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") Instant uploadedAt,
        String uploadedByEmployeeCode
) {
    public static CeaClaimDocumentResponse from(EmployeeCeaClaimDocument doc) {
        return new CeaClaimDocumentResponse(
                doc.getId(),
                doc.getClaim().getId(),
                doc.getDocumentType(),
                doc.getEmployeeDocument().getId(),
                doc.getEmployeeDocument().getOriginalFilename() != null
                        ? doc.getEmployeeDocument().getOriginalFilename() : doc.getEmployeeDocument().getDocumentTitle(),
                doc.getEmployeeDocument().getMimeType(),
                doc.getEmployeeDocument().getFileSizeBytes(),
                doc.getUploadedAt(),
                doc.getUploadedBy().getEmployeeCode());
    }
}
