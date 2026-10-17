package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostReconciliationEvidence;

import java.time.Instant;
import java.time.LocalDate;

public record ReconciliationEvidenceResponse(
        Long id,
        Long requestId,
        String refType,
        String refText,
        LocalDate refDate,
        String notes,
        String uploadedBy,
        Instant uploadedAt
) {
    public static ReconciliationEvidenceResponse from(PostReconciliationEvidence e) {
        return new ReconciliationEvidenceResponse(
                e.getId(),
                e.getRequest().getId(),
                e.getRefType(),
                e.getRefText(),
                e.getRefDate(),
                e.getNotes(),
                e.getUploadedBy(),
                e.getUploadedAt()
        );
    }
}
