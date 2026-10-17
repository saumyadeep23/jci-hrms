package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TravelClaimDocument;

import java.time.Instant;

/** Employee portal: one evidence document linked to a {@code TravelClaim} (TA3). */
public record TravelClaimDocumentResponse(
        Long id,
        Long claimId,
        String category,
        Long legId,
        Integer legSequenceNo,
        Long stayId,
        Integer staySequenceNo,
        Long employeeDocumentId,
        String originalFilename,
        String mimeType,
        Long fileSizeBytes,
        Instant uploadedAt,
        String uploadedByEmployeeCode
) {
    public static TravelClaimDocumentResponse from(TravelClaimDocument doc) {
        return new TravelClaimDocumentResponse(
                doc.getId(), doc.getClaim().getId(), doc.getCategory(),
                doc.getLeg() != null ? doc.getLeg().getId() : null,
                doc.getLeg() != null ? doc.getLeg().getSequenceNo() : null,
                doc.getStay() != null ? doc.getStay().getId() : null,
                doc.getStay() != null ? doc.getStay().getSequenceNo() : null,
                doc.getEmployeeDocument().getId(),
                doc.getEmployeeDocument().getOriginalFilename() != null
                        ? doc.getEmployeeDocument().getOriginalFilename() : doc.getEmployeeDocument().getDocumentTitle(),
                doc.getEmployeeDocument().getMimeType(),
                doc.getEmployeeDocument().getFileSizeBytes(),
                doc.getUploadedAt(),
                doc.getUploadedBy().getEmployeeCode());
    }
}
